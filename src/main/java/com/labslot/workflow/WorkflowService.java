package com.labslot.workflow;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.artifact.Artifact;
import com.labslot.artifact.ArtifactRepository;
import com.labslot.artifact.ArtifactResponse;
import com.labslot.common.BadRequestException;
import com.labslot.common.ConflictException;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.file.FileService;
import com.labslot.file.UploadedFile;
import com.labslot.planner.PlanRationaleBuilder;
import com.labslot.planner.WorkflowPlanner;
import com.labslot.storage.StorageService;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolRegistry;
import com.labslot.workspace.WorkspaceService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class WorkflowService {

    private final WorkspaceService workspaceService;
    private final FileService fileService;
    private final WorkflowPlanner planner;
    private final PlanRationaleBuilder rationaleBuilder;
    private final ResourceBudgetEstimator budgetEstimator;
    private final PlanValidator planValidator;
    private final ToolRegistry toolRegistry;
    private final DagExecutor dagExecutor;
    private final StorageService storageService;
    private final WorkflowRepository workflowRepository;
    private final WorkflowExecutionRepository executionRepository;
    private final WorkflowStepRepository stepRepository;
    private final ExecutionEventRepository eventRepository;
    private final ArtifactRepository artifactRepository;
    private final ApprovalRepository approvalRepository;
    private final StepMemoService stepMemoService;
    private final ObjectMapper objectMapper;

    public WorkflowService(
            WorkspaceService workspaceService,
            FileService fileService,
            WorkflowPlanner planner,
            PlanRationaleBuilder rationaleBuilder,
            ResourceBudgetEstimator budgetEstimator,
            PlanValidator planValidator,
            ToolRegistry toolRegistry,
            DagExecutor dagExecutor,
            StorageService storageService,
            WorkflowRepository workflowRepository,
            WorkflowExecutionRepository executionRepository,
            WorkflowStepRepository stepRepository,
            ExecutionEventRepository eventRepository,
            ArtifactRepository artifactRepository,
            ApprovalRepository approvalRepository,
            StepMemoService stepMemoService,
            ObjectMapper objectMapper
    ) {
        this.workspaceService = workspaceService;
        this.fileService = fileService;
        this.planner = planner;
        this.rationaleBuilder = rationaleBuilder;
        this.budgetEstimator = budgetEstimator;
        this.planValidator = planValidator;
        this.toolRegistry = toolRegistry;
        this.dagExecutor = dagExecutor;
        this.storageService = storageService;
        this.workflowRepository = workflowRepository;
        this.executionRepository = executionRepository;
        this.stepRepository = stepRepository;
        this.eventRepository = eventRepository;
        this.artifactRepository = artifactRepository;
        this.approvalRepository = approvalRepository;
        this.stepMemoService = stepMemoService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public WorkflowDtos.PlanResponse planWorkflow(UUID workspaceId, WorkflowDtos.PlanWorkflowRequest request) {
        workspaceService.getOrCreate(workspaceId);
        List<UploadedFile> files = request.fileIds().stream()
                .distinct()
                .map(id -> fileService.requireReadyFile(workspaceId, id))
                .toList();

        WorkflowPlan rawPlan = planner.plan(request.prompt(), files);
        WorkflowPlan plan = rationaleBuilder.enrich(rawPlan, files, request.prompt());
        planValidator.validateAndSort(workspaceId, plan);
        ResourceBudgetEstimator.BudgetEstimate budget = budgetEstimator.estimate(plan, files);
        if (!budget.withinBudget()) {
            throw new BadRequestException(budget.advice());
        }

        WorkflowStatus status = plan.requiresApproval()
                ? WorkflowStatus.WAITING_FOR_APPROVAL
                : WorkflowStatus.CREATED;
        Workflow workflow = new Workflow(
                workspaceId,
                plan.title(),
                request.prompt().trim(),
                plan.plannerSource(),
                plan.schemaVersion(),
                toJson(plan),
                status,
                plan.requiresApproval(),
                Instant.now()
        );
        workflow.updatePlanExplainability(toJson(plan.rationale()), toJson(plan.slots()));
        Workflow saved = workflowRepository.save(workflow);
        if (plan.requiresApproval()) {
            approvalRepository.save(new Approval(saved.getId(), workspaceId, "PENDING", Instant.now()));
        }
        return new WorkflowDtos.PlanResponse(saved.getId(), saved.getStatus(), plan, budget);
    }

    @Transactional(readOnly = true)
    public ResourceBudgetEstimator.BudgetEstimate estimateWorkflow(UUID workspaceId, WorkflowDtos.PlanWorkflowRequest request) {
        List<UploadedFile> files = request.fileIds().stream()
                .distinct()
                .map(id -> fileService.requireReadyFile(workspaceId, id))
                .toList();
        WorkflowPlan plan = rationaleBuilder.enrich(planner.plan(request.prompt(), files), files, request.prompt());
        return budgetEstimator.estimate(plan, files);
    }

    @Transactional
    public WorkflowDtos.ApprovalResponse approveWorkflow(UUID workspaceId, Long workflowId) {
        Workflow workflow = requireWorkflow(workspaceId, workflowId);
        Instant now = Instant.now();
        Approval approval = approvalRepository.findFirstByWorkflowIdOrderByCreatedAtDesc(workflowId)
                .orElseGet(() -> new Approval(workflowId, workspaceId, "PENDING", now));
        approval.decide("APPROVED", now);
        Approval saved = approvalRepository.save(approval);
        if (workflow.getStatus() == WorkflowStatus.WAITING_FOR_APPROVAL) {
            workflow.updateStatus(WorkflowStatus.CREATED, null);
            workflowRepository.save(workflow);
        }
        return new WorkflowDtos.ApprovalResponse(saved.getId(), saved.getWorkflowId(), saved.getDecision(), saved.getDecidedAt());
    }

    @Transactional
    public WorkflowDtos.ExecutionStatusResponse resumeWorkflow(UUID workspaceId, Long workflowId) {
        Workflow workflow = requireWorkflow(workspaceId, workflowId);
        WorkflowExecution previous = executionRepository.findFirstByWorkflowIdOrderByCreatedAtDesc(workflowId)
                .orElseThrow(() -> new BadRequestException("Workflow has no previous execution to resume."));
        if (previous.getStatus() == WorkflowStatus.COMPLETED) {
            return buildStatusResponse(workflow, previous);
        }
        if (previous.getStatus() == WorkflowStatus.RUNNING || previous.getStatus() == WorkflowStatus.QUEUED) {
            throw new ConflictException("Workflow is already running");
        }

        WorkflowPlan plan = fromJson(workflow.getPlanJson());
        List<WorkflowPlan.PlanNode> sortedNodes = planValidator.validateAndSort(workspaceId, plan);
        List<WorkflowStep> prevSteps = stepRepository.findByExecutionIdOrderByStepOrderAsc(previous.getId());
        List<Artifact> prevArtifacts = artifactRepository.findByExecutionIdOrderByIdAsc(previous.getId());

        java.util.Map<String, List<ToolInput>> reusableOutputs = new java.util.LinkedHashMap<>();
        for (WorkflowStep s : prevSteps) {
            if (s.getStatus() != StepStatus.COMPLETED) continue;
            List<Artifact> stepArts = prevArtifacts.stream()
                    .filter(a -> s.getNodeId().equals(a.getStepNodeId()))
                    .toList();
            List<ToolInput> inputs = new java.util.ArrayList<>();
            boolean allExist = !stepArts.isEmpty();
            for (Artifact a : stepArts) {
                try {
                    java.nio.file.Path p = storageService.resolvePath(a.getStorageKey());
                    if (java.nio.file.Files.isRegularFile(p) && java.nio.file.Files.size(p) > 0) {
                        inputs.add(new ToolInput(p, a.getFileName(), a.getMimeType(), a.getSizeBytes()));
                    } else {
                        allExist = false;
                    }
                } catch (Exception ex) {
                    allExist = false;
                }
            }
            if (allExist) {
                reusableOutputs.put(s.getNodeId(), inputs);
            }
        }

        Instant now = Instant.now();
        WorkflowExecution execution = executionRepository.save(new WorkflowExecution(
                workflow.getId(), workspaceId, null, now
        ));
        for (int i = 0; i < sortedNodes.size(); i++) {
            WorkflowPlan.PlanNode node = sortedNodes.get(i);
            WorkflowStep step = new WorkflowStep(
                    execution.getId(), node.id(), i + 1, node.tool(),
                    toJson(node.dependsOn() != null ? node.dependsOn() : List.of()),
                    toJson(Map.of(
                            "label", node.label() != null ? node.label() : node.tool(),
                            "inputRefs", node.inputRefs() != null ? node.inputRefs() : List.of(),
                            "params", redactSecretParams(node.params())
                    )),
                    node.retry() != null ? node.retry().maxAttempts() : 1
            );
            if (reusableOutputs.containsKey(node.id())) {
                step.markCompleted(toJson(Map.of("resumed", true)), "[]");
            }
            stepRepository.save(step);
        }
        workflow.updateStatus(WorkflowStatus.QUEUED, null);
        workflowRepository.save(workflow);

        eventRepository.save(new ExecutionEvent(
                execution.getId(), null, "INFO", "DAG_RESUME_SCHEDULED",
                "Resuming from failed node, reusing " + reusableOutputs.size() + " completed step(s)", null
        ));

        Long execId = execution.getId();
        Long wfId = workflow.getId();
        Runnable dispatch = () -> dagExecutor.submitResumeAsync(execId, wfId, workspaceId, plan, sortedNodes, reusableOutputs);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch.run();
                }
            });
        } else {
            dispatch.run();
        }
        return buildStatusResponse(workflow, execution);
    }

    @Transactional
    public WorkflowDtos.WorkflowDetailResponse createWorkflow(UUID workspaceId, WorkflowDtos.CreateWorkflowRequest request) {
        workspaceService.getOrCreate(workspaceId);
        planValidator.validateAndSort(workspaceId, request.plan());

        String title = (request.title() != null && !request.title().isBlank())
                ? request.title().trim()
                : request.plan().title();
        Workflow workflow = new Workflow(
                workspaceId,
                title != null ? title : "Custom Workflow",
                request.prompt() != null ? request.prompt().trim() : "",
                request.plan().plannerSource() != null ? request.plan().plannerSource() : "MANUAL",
                request.plan().schemaVersion(),
                toJson(request.plan()),
                WorkflowStatus.CREATED,
                request.plan().requiresApproval(),
                Instant.now()
        );
        return toDetailResponse(workflowRepository.save(workflow));
    }

    @Transactional
    public WorkflowDtos.ExecutionStatusResponse runManualTool(
            UUID workspaceId,
            WorkflowDtos.ManualToolRunRequest request,
            String idempotencyKey
    ) {
        var tool = toolRegistry.getRequired(request.toolName());
        List<UploadedFile> files = request.fileIds().stream()
                .distinct()
                .map(id -> fileService.requireReadyFile(workspaceId, id))
                .toList();
        List<String> fileRefs = files.stream().map(f -> "file:" + f.getId()).toList();
        WorkflowPlan.PlanNode node = new WorkflowPlan.PlanNode(
                "manual-1",
                tool.descriptor().name(),
                tool.descriptor().label(),
                List.of(),
                fileRefs,
                request.params() != null ? request.params() : Map.of(),
                new WorkflowPlan.RetrySpec(1, 0),
                60,
                "FAIL_WORKFLOW"
        );
        WorkflowPlan plan = new WorkflowPlan(
                WorkflowPlan.CURRENT_VERSION,
                tool.descriptor().label(),
                "MANUAL",
                false,
                files.stream().map(f -> new WorkflowPlan.PlanInput("file:" + f.getId(), f.getFileExtension())).toList(),
                List.of(node),
                List.of("step:manual-1.output[*]")
        );
        WorkflowDtos.WorkflowDetailResponse created = createWorkflow(
                workspaceId,
                new WorkflowDtos.CreateWorkflowRequest(tool.descriptor().label(), "Manual toolkit run: " + tool.descriptor().label(), plan)
        );
        return executeWorkflow(workspaceId, created.id(), idempotencyKey);
    }

    @Transactional(readOnly = true)
    public WorkflowDtos.WorkflowDetailResponse getWorkflow(UUID workspaceId, Long workflowId) {
        return toDetailResponse(requireWorkflow(workspaceId, workflowId));
    }

    @Transactional
    public WorkflowDtos.ExecutionStatusResponse executeWorkflow(UUID workspaceId, Long workflowId, String idempotencyKey) {
        Workflow workflow = requireWorkflow(workspaceId, workflowId);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<WorkflowExecution> existing = executionRepository
                    .findByWorkspaceIdAndIdempotencyKey(workspaceId, idempotencyKey.trim());
            if (existing.isPresent()) {
                return buildStatusResponse(workflow, existing.get());
            }
        }
        if (workflow.getStatus() == WorkflowStatus.RUNNING || workflow.getStatus() == WorkflowStatus.QUEUED) {
            throw new ConflictException("Workflow is already running");
        }

        WorkflowPlan plan = fromJson(workflow.getPlanJson());
        List<WorkflowPlan.PlanNode> sortedNodes = planValidator.validateAndSort(workspaceId, plan);

        Instant now = Instant.now();
        WorkflowExecution execution = executionRepository.save(new WorkflowExecution(
                workflow.getId(),
                workspaceId,
                (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey.trim() : null,
                now
        ));

        for (int i = 0; i < sortedNodes.size(); i++) {
            WorkflowPlan.PlanNode node = sortedNodes.get(i);
            stepRepository.save(new WorkflowStep(
                    execution.getId(),
                    node.id(),
                    i + 1,
                    node.tool(),
                    toJson(node.dependsOn() != null ? node.dependsOn() : List.of()),
                    toJson(Map.of(
                            "label", node.label() != null ? node.label() : node.tool(),
                            "inputRefs", node.inputRefs() != null ? node.inputRefs() : List.of(),
                            "params", redactSecretParams(node.params())
                    )),
                    node.retry() != null ? node.retry().maxAttempts() : 1
            ));
        }

        workflow.updateStatus(WorkflowStatus.QUEUED, null);
        workflowRepository.save(workflow);

        eventRepository.save(new ExecutionEvent(
                execution.getId(), null, "INFO", "PLAN_VALIDATED",
                "Validated DAG with " + sortedNodes.size() + " step(s)", null
        ));

        Long executionId = execution.getId();
        Long workflowDbId = workflow.getId();
        Runnable dispatchAsync = () -> dagExecutor.submitAsync(executionId, workflowDbId, workspaceId, plan, sortedNodes);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatchAsync.run();
                }
            });
        } else {
            dispatchAsync.run();
        }
        return buildStatusResponse(workflow, execution);
    }

    @Transactional
    public WorkflowDtos.ExecutionStatusResponse cancelWorkflow(UUID workspaceId, Long workflowId) {
        Workflow workflow = requireWorkflow(workspaceId, workflowId);
        WorkflowExecution execution = executionRepository.findFirstByWorkflowIdOrderByCreatedAtDesc(workflowId)
                .orElseThrow(() -> new BadRequestException("Workflow has not been executed yet"));
        if (execution.getStatus() == WorkflowStatus.COMPLETED
                || execution.getStatus() == WorkflowStatus.FAILED
                || execution.getStatus() == WorkflowStatus.CANCELLED) {
            return buildStatusResponse(workflow, execution);
        }
        dagExecutor.requestCancel(execution.getId());
        execution.markFinished(WorkflowStatus.CANCELLED, "Cancelled by user", Instant.now());
        workflow.updateStatus(WorkflowStatus.CANCELLED, "Cancelled by user");
        return buildStatusResponse(workflow, execution);
    }

    @Transactional(readOnly = true)
    public WorkflowDtos.ExecutionStatusResponse getStatus(UUID workspaceId, Long workflowId) {
        Workflow workflow = requireWorkflow(workspaceId, workflowId);
        WorkflowExecution execution = executionRepository.findFirstByWorkflowIdOrderByCreatedAtDesc(workflowId)
                .orElse(null);
        if (execution == null) {
            return new WorkflowDtos.ExecutionStatusResponse(
                    workflow.getId(), null, workflow.getTitle(), workflow.getStatus(),
                    null, null, null, workflow.getErrorMessage(), List.of(), List.of(), List.of()
            );
        }
        return buildStatusResponse(workflow, execution);
    }

    @Transactional(readOnly = true)
    public List<WorkflowDtos.HistoryItemResponse> listHistory(UUID workspaceId) {
        return workflowRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId).stream()
                .map(wf -> {
                    WorkflowExecution exec = executionRepository.findFirstByWorkflowIdOrderByCreatedAtDesc(wf.getId()).orElse(null);
                    int artifactCount = exec != null ? artifactRepository.findByExecutionIdOrderByIdAsc(exec.getId()).size() : 0;
                    return new WorkflowDtos.HistoryItemResponse(
                            wf.getId(),
                            wf.getTitle(),
                            wf.getPromptText(),
                            wf.getStatus(),
                            exec != null ? exec.getId() : null,
                            exec != null ? exec.getDurationMs() : null,
                            artifactCount,
                            wf.getCreatedAt(),
                            wf.getUpdatedAt()
                    );
                })
                .toList();
    }

    @Transactional
    public void deleteHistory(UUID workspaceId, Long workflowId) {
        Workflow workflow = requireWorkflow(workspaceId, workflowId);
        for (WorkflowExecution exec : executionRepository.findByWorkflowId(workflowId)) {
            dagExecutor.requestCancel(exec.getId());
            for (Artifact artifact : artifactRepository.findByExecutionIdOrderByIdAsc(exec.getId())) {
                storageService.delete(artifact.getStorageKey());
            }
        }
        workflowRepository.delete(workflow);
    }

    private Workflow requireWorkflow(UUID workspaceId, Long workflowId) {
        return workflowRepository.findByIdAndWorkspaceId(workflowId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Workflow not found: " + workflowId));
    }

    private WorkflowDtos.WorkflowDetailResponse toDetailResponse(Workflow wf) {
        Long latestExecId = executionRepository.findFirstByWorkflowIdOrderByCreatedAtDesc(wf.getId())
                .map(WorkflowExecution::getId)
                .orElse(null);
        return new WorkflowDtos.WorkflowDetailResponse(
                wf.getId(),
                wf.getTitle(),
                wf.getPromptText(),
                wf.getPlannerSource(),
                wf.getSchemaVersion(),
                wf.getStatus(),
                wf.isRequiresApproval(),
                fromJson(wf.getPlanJson()),
                latestExecId,
                wf.getCreatedAt(),
                wf.getUpdatedAt()
        );
    }

    private WorkflowDtos.ExecutionStatusResponse buildStatusResponse(Workflow wf, WorkflowExecution exec) {
        List<WorkflowDtos.StepStatusView> steps = stepRepository.findByExecutionIdOrderByStepOrderAsc(exec.getId())
                .stream()
                .map(s -> {
                    JsonNode inputNode = parseJsonNode(s.getInputJson());
                    String label = (inputNode != null && inputNode.hasNonNull("label"))
                            ? inputNode.get("label").asText()
                            : s.getToolName();
                    return new WorkflowDtos.StepStatusView(
                            s.getNodeId(),
                            s.getStepOrder(),
                            s.getToolName(),
                            label,
                            s.getStatus(),
                            s.getAttemptCount(),
                            s.getMaxAttempts(),
                            s.getStartedAt(),
                            s.getFinishedAt(),
                            s.getErrorMessage(),
                            parseJsonNode(s.getOutputJson()),
                            parseJsonNode(s.getValidationJson())
                    );
                })
                .toList();
        List<WorkflowDtos.EventView> events = eventRepository.findByExecutionIdOrderByCreatedAtAsc(exec.getId())
                .stream()
                .map(e -> new WorkflowDtos.EventView(
                        e.getStepNodeId(), e.getLevel(), e.getEventType(), e.getMessage(), e.getCreatedAt()
                ))
                .toList();
        List<ArtifactResponse> artifacts = artifactRepository.findByExecutionIdOrderByIdAsc(exec.getId())
                .stream()
                .map(ArtifactResponse::from)
                .toList();
        return new WorkflowDtos.ExecutionStatusResponse(
                wf.getId(),
                exec.getId(),
                wf.getTitle(),
                exec.getStatus(),
                exec.getStartedAt(),
                exec.getFinishedAt(),
                exec.getDurationMs(),
                exec.getErrorMessage(),
                steps,
                events,
                artifacts
        );
    }

    private Map<String, Object> redactSecretParams(Map<String, Object> params) {
        if (params == null || params.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> clean = new java.util.LinkedHashMap<>();
        params.forEach((k, v) -> {
            String lower = k.toLowerCase();
            if (lower.contains("password") || lower.contains("passphrase") || lower.contains("secret")) {
                clean.put(k, "***");
            } else {
                clean.put(k, v);
            }
        });
        return clean;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new BadRequestException("Invalid JSON structure");
        }
    }

    private WorkflowPlan fromJson(String raw) {
        try {
            return objectMapper.readValue(raw, WorkflowPlan.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Stored workflow plan is unreadable", ex);
        }
    }

    private JsonNode parseJsonNode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }
}
