package com.labslot.workflow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileService;
import com.labslot.file.UploadedFile;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolRegistry;
import com.labslot.tool.WorkPilotTool;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PlanValidator {

    private static final Pattern NODE_ID_PATTERN = Pattern.compile("^[a-z0-9-]+$");
    private static final Pattern FILE_REF_PATTERN = Pattern.compile("^file:(\\d+)$");
    private static final Pattern STEP_REF_PATTERN = Pattern.compile("^step:([a-z0-9-]+)\\.output\\[(\\d+|\\*)\\]$");

    private final ToolRegistry toolRegistry;
    private final FileService fileService;
    private final int maxNodes;

    public PlanValidator(
            ToolRegistry toolRegistry,
            FileService fileService,
            @Value("${app.execution.max-nodes-per-workflow:15}") int maxNodes
    ) {
        this.toolRegistry = toolRegistry;
        this.fileService = fileService;
        this.maxNodes = maxNodes;
    }

    public List<WorkflowPlan.PlanNode> validateAndSort(UUID workspaceId, WorkflowPlan plan) {
        if (plan == null) {
            throw new BadRequestException("Workflow plan is required");
        }
        if (!WorkflowPlan.CURRENT_VERSION.equals(plan.schemaVersion())) {
            throw new BadRequestException("Unsupported workflow schemaVersion: " + plan.schemaVersion());
        }
        if (plan.nodes() == null || plan.nodes().isEmpty()) {
            throw new BadRequestException("Workflow plan must contain at least 1 step");
        }
        if (plan.nodes().size() > maxNodes) {
            throw new BadRequestException("Workflow plan exceeds maximum steps (" + maxNodes + ")");
        }

        Map<String, WorkflowPlan.PlanNode> byId = new LinkedHashMap<>();
        for (WorkflowPlan.PlanNode node : plan.nodes()) {
            if (node.id() == null || !NODE_ID_PATTERN.matcher(node.id()).matches()) {
                throw new BadRequestException("Invalid node id: " + node.id());
            }
            if (byId.put(node.id(), node) != null) {
                throw new BadRequestException("Duplicate node id: " + node.id());
            }
            if (!toolRegistry.exists(node.tool())) {
                throw new BadRequestException("Tool is not registered or allowed: " + node.tool());
            }
        }

        // Verify dependencies exist and compute topological order via Kahn's algorithm
        Map<String, Integer> inDegree = new HashMap<>();
        Map<String, List<String>> adjacency = new HashMap<>();
        for (WorkflowPlan.PlanNode node : byId.values()) {
            inDegree.put(node.id(), 0);
            adjacency.put(node.id(), new ArrayList<>());
        }
        for (WorkflowPlan.PlanNode node : byId.values()) {
            List<String> deps = node.dependsOn() != null ? node.dependsOn() : List.of();
            for (String dep : deps) {
                if (!byId.containsKey(dep)) {
                    throw new BadRequestException("Node '" + node.id() + "' depends on unknown node '" + dep + "'");
                }
                adjacency.get(dep).add(node.id());
                inDegree.merge(node.id(), 1, Integer::sum);
            }
        }

        Deque<String> queue = new ArrayDeque<>();
        for (var entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                queue.add(entry.getKey());
            }
        }

        List<WorkflowPlan.PlanNode> sorted = new ArrayList<>();
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            sorted.add(byId.get(current));
            for (String next : adjacency.get(current)) {
                int remaining = inDegree.merge(next, -1, Integer::sum);
                if (remaining == 0) {
                    queue.add(next);
                }
            }
        }
        if (sorted.size() != byId.size()) {
            throw new BadRequestException("Workflow plan contains a dependency cycle");
        }

        // Verify file ownership, step output references, AND type-graph compatibility across chained steps
        Set<String> seenNodeIds = new HashSet<>();
        Map<String, List<String>> outputMimesByNode = new HashMap<>();

        for (WorkflowPlan.PlanNode node : sorted) {
            List<String> refs = node.inputRefs() != null ? node.inputRefs() : List.of();
            if (refs.isEmpty()) {
                throw new BadRequestException("Node '" + node.id() + "' must declare at least 1 inputRef");
            }

            WorkPilotTool tool = toolRegistry.getRequired(node.tool());
            ToolDescriptor descriptor = tool.descriptor();
            Set<String> acceptedMimes = new HashSet<>(descriptor.acceptedMimeTypes());
            int resolvedInputCount = 0;

            for (String ref : refs) {
                var fileMatcher = FILE_REF_PATTERN.matcher(ref);
                var stepMatcher = STEP_REF_PATTERN.matcher(ref);
                if (fileMatcher.matches()) {
                    long fileId = Long.parseLong(fileMatcher.group(1));
                    UploadedFile file = fileService.requireReadyFile(workspaceId, fileId);
                    resolvedInputCount++;
                    if (file.getDetectedMime() != null && !acceptedMimes.isEmpty()
                            && !acceptedMimes.contains(file.getDetectedMime())) {
                        throw new BadRequestException(
                                "Step '" + stepLabel(node) + "' expects " + descriptor.acceptedExtensions()
                                        + ", but file '" + file.getOriginalName() + "' is '"
                                        + file.getFileExtension() + "'. Add a conversion step first.");
                    }
                } else if (stepMatcher.matches()) {
                    String refNode = stepMatcher.group(1);
                    String indexToken = stepMatcher.group(2);
                    if (!seenNodeIds.contains(refNode)) {
                        throw new BadRequestException("Node '" + node.id() + "' references step output from '"
                                + refNode + "' which must appear earlier in dependsOn");
                    }
                    List<String> deps = node.dependsOn() != null ? node.dependsOn() : List.of();
                    if (!deps.contains(refNode) && !isTransitiveDep(node.id(), refNode, byId)) {
                        throw new BadRequestException("Node '" + node.id() + "' must depend on '" + refNode + "'");
                    }
                    resolvedInputCount++;
                    // Validate propagated MIME compatibility (if producer declared outputMimeTypes)
                    List<String> producerMimes = outputMimesByNode.getOrDefault(refNode, List.of());
                    if (!producerMimes.isEmpty() && !acceptedMimes.isEmpty()) {
                        boolean anyCompatible = producerMimes.stream().anyMatch(acceptedMimes::contains);
                        if (!anyCompatible) {
                            throw new BadRequestException(
                                    "Step '" + stepLabel(node) + "' expects " + descriptor.acceptedExtensions()
                                            + ", but previous step '" + refNode + "' produces " + producerMimes + ".");
                        }
                    }
                    if ("*".equals(indexToken) && descriptor.minInputs() > resolvedInputCount) {
                        // Wildcard expansion may produce multiple items at runtime.
                        resolvedInputCount = Math.max(resolvedInputCount, descriptor.minInputs());
                    }
                } else {
                    throw new BadRequestException("Invalid inputRef format: " + ref);
                }
            }

            if (resolvedInputCount < descriptor.minInputs()) {
                throw new BadRequestException(
                        "Step '" + stepLabel(node) + "' needs at least " + descriptor.minInputs()
                                + " compatible input(s), got " + resolvedInputCount + ".");
            }

            outputMimesByNode.put(node.id(), descriptor.outputMimeTypes() != null ? descriptor.outputMimeTypes() : List.of());
            seenNodeIds.add(node.id());
        }

        return sorted;
    }

    private String stepLabel(WorkflowPlan.PlanNode node) {
        return node.label() != null && !node.label().isBlank() ? node.label() : node.tool();
    }

    private boolean isTransitiveDep(String nodeId, String targetDep, Map<String, WorkflowPlan.PlanNode> byId) {
        Deque<String> stack = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        stack.push(nodeId);
        while (!stack.isEmpty()) {
            String cur = stack.pop();
            WorkflowPlan.PlanNode n = byId.get(cur);
            if (n == null || n.dependsOn() == null) {
                continue;
            }
            for (String d : n.dependsOn()) {
                if (d.equals(targetDep)) {
                    return true;
                }
                if (visited.add(d)) {
                    stack.push(d);
                }
            }
        }
        return false;
    }
}
