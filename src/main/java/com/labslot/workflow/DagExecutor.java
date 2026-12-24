package com.labslot.workflow;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.artifact.Artifact;
import com.labslot.artifact.ArtifactRepository;
import com.labslot.file.FileService;
import com.labslot.file.UploadedFile;
import com.labslot.storage.StorageService;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolRegistry;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class DagExecutor {

    private static final Logger log = LoggerFactory.getLogger(DagExecutor.class);
    private static final Pattern FILE_REF_PATTERN = Pattern.compile("^file:(\\d+)$");
    private static final Pattern STEP_REF_PATTERN = Pattern.compile("^step:([a-z0-9-]+)\\.output\\[(\\d+|\\*)\\]$");

    private final ToolRegistry toolRegistry;
    private final FileService fileService;
    private final StorageService storageService;
    private final OutputValidator outputValidator;
    private final QualityGateEvaluator qualityGateEvaluator;
    private final StepMemoService stepMemoService;
    private final WorkflowRepository workflowRepository;
    private final WorkflowExecutionRepository executionRepository;
    private final WorkflowStepRepository stepRepository;
    private final ExecutionEventRepository eventRepository;
    private final ArtifactRepository artifactRepository;
    private final ObjectMapper objectMapper;
    private final Duration artifactTtl;
    private final int defaultTimeoutSeconds;

    private final ExecutorService stepPool;
    private final ExecutorService coordinatorPool;
    private final ConcurrentHashMap<Long, AtomicBoolean> cancelFlags = new ConcurrentHashMap<>();

    public DagExecutor(
            ToolRegistry toolRegistry,
            FileService fileService,
            StorageService storageService,
            OutputValidator outputValidator,
            QualityGateEvaluator qualityGateEvaluator,
            StepMemoService stepMemoService,
            WorkflowRepository workflowRepository,
            WorkflowExecutionRepository executionRepository,
            WorkflowStepRepository stepRepository,
            ExecutionEventRepository eventRepository,
            ArtifactRepository artifactRepository,
            ObjectMapper objectMapper,
            @Value("${app.execution.max-threads:2}") int maxThreads,
            @Value("${app.execution.default-timeout-seconds:60}") int defaultTimeoutSeconds,
            @Value("${app.storage.ttl-minutes:120}") long ttlMinutes) {
        this.toolRegistry = toolRegistry;
        this.fileService = fileService;
        this.storageService = storageService;
        this.outputValidator = outputValidator;
        this.qualityGateEvaluator = qualityGateEvaluator;
        this.stepMemoService = stepMemoService;
        this.workflowRepository = workflowRepository;
        this.executionRepository = executionRepository;
        this.stepRepository = stepRepository;
        this.eventRepository = eventRepository;
        this.artifactRepository = artifactRepository;
        this.objectMapper = objectMapper;
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
        this.artifactTtl = Duration.ofMinutes(ttlMinutes);

        int bounded = Math.max(1, maxThreads);
        AtomicInteger counter = new AtomicInteger(1);
        this.stepPool = Executors.newFixedThreadPool(bounded, r -> {
            Thread t = new Thread(r, "workpilot-step-" + counter.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
        this.coordinatorPool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "workpilot-coord-" + counter.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
    }

    public void submitAsync(Long executionId, Long workflowId, UUID workspaceId, WorkflowPlan plan,
            List<WorkflowPlan.PlanNode> sortedNodes) {
        submitResumeAsync(executionId, workflowId, workspaceId, plan, sortedNodes, Map.of());
    }

    public void submitResumeAsync(Long executionId, Long workflowId, UUID workspaceId, WorkflowPlan plan,
            List<WorkflowPlan.PlanNode> sortedNodes, Map<String, List<ToolInput>> preloadedOutputs) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        cancelFlags.put(executionId, cancelled);
        coordinatorPool.submit(() -> runExecution(executionId, workflowId, workspaceId, plan, sortedNodes,
                preloadedOutputs, cancelled));
    }

    public boolean requestCancel(Long executionId) {
        AtomicBoolean flag = cancelFlags.get(executionId);
        if (flag != null) {
            flag.set(true);
            return true;
        }
        return false;
    }

    // Package-private for deterministic unit testing
    void runExecution(
            Long executionId,
            Long workflowId,
            UUID workspaceId,
            WorkflowPlan plan,
            List<WorkflowPlan.PlanNode> sortedNodes,
            AtomicBoolean cancelled) {
        runExecution(executionId, workflowId, workspaceId, plan, sortedNodes, Map.of(), cancelled);
    }

    void runExecution(
            Long executionId,
            Long workflowId,
            UUID workspaceId,
            WorkflowPlan plan,
            List<WorkflowPlan.PlanNode> sortedNodes,
            Map<String, List<ToolInput>> preloadedOutputs,
            AtomicBoolean cancelled) {
        Path jobDir = storageService.createTempDirectory("exec-" + executionId);
        try {
            updateExecutionRunning(executionId, workflowId);
            emitEvent(executionId, null, "INFO", "EXECUTION_STARTED",
                    "Started executing " + sortedNodes.size() + " step(s)", null);

            List<WorkflowStep> stepEntities = stepRepository.findByExecutionIdOrderByStepOrderAsc(executionId);
            Map<String, WorkflowStep> stepByNodeId = new HashMap<>();
            for (WorkflowStep step : stepEntities) {
                stepByNodeId.put(step.getNodeId(), step);
            }

            Set<String> completed = ConcurrentHashMap.newKeySet();
            Set<String> failedOrSkipped = ConcurrentHashMap.newKeySet();
            Set<String> pending = new HashSet<>();
            for (WorkflowPlan.PlanNode node : sortedNodes) {
                pending.add(node.id());
            }

            Map<String, List<ToolInput>> producedOutputs = new ConcurrentHashMap<>();
            if (preloadedOutputs != null && !preloadedOutputs.isEmpty()) {
                for (var entry : preloadedOutputs.entrySet()) {
                    producedOutputs.put(entry.getKey(), entry.getValue());
                    completed.add(entry.getKey());
                    pending.remove(entry.getKey());
                }
                emitEvent(executionId, null, "INFO", "DAG_RESUMED",
                        "Resumed execution reusing " + preloadedOutputs.size() + " completed step(s)", null);
            }
            Map<String, Future<StepOutcome>> inFlight = new LinkedHashMap<>();
            Set<String> finalOutputRefs = new HashSet<>(plan.finalOutputs() != null ? plan.finalOutputs() : List.of());
            boolean workflowAborted = false;
            String fatalError = null;

            while (!pending.isEmpty() || !inFlight.isEmpty()) {
                if (cancelled.get()) {
                    workflowAborted = true;
                    fatalError = "Execution cancelled by user";
                    for (Future<?> f : inFlight.values()) {
                        f.cancel(true);
                    }
                    inFlight.clear();
                    for (String id : pending) {
                        markStepSkipped(stepByNodeId.get(id), executionId, "Cancelled before execution");
                    }
                    pending.clear();
                    break;
                }

                // Launch ready nodes concurrently up to pool capacity
                List<String> toRemoveFromPending = new ArrayList<>();
                for (WorkflowPlan.PlanNode node : sortedNodes) {
                    if (!pending.contains(node.id())) {
                        continue;
                    }
                    List<String> deps = node.dependsOn() != null ? node.dependsOn() : List.of();
                    boolean depFailed = deps.stream().anyMatch(failedOrSkipped::contains);
                    if (depFailed) {
                        failedOrSkipped.add(node.id());
                        markStepSkipped(stepByNodeId.get(node.id()), executionId,
                                "Skipped because a prerequisite step failed or was skipped");
                        toRemoveFromPending.add(node.id());
                        continue;
                    }
                    boolean ready = deps.stream().allMatch(completed::contains);
                    if (ready) {
                        toRemoveFromPending.add(node.id());
                        WorkflowStep entity = stepByNodeId.get(node.id());
                        Future<StepOutcome> future = stepPool.submit(() -> executeNode(executionId, workspaceId, node,
                                entity, producedOutputs, jobDir, finalOutputRefs, cancelled));
                        inFlight.put(node.id(), future);
                    }
                }
                toRemoveFromPending.forEach(pending::remove);

                // Collect finished futures
                List<String> finishedKeys = new ArrayList<>();
                for (var entry : inFlight.entrySet()) {
                    Future<StepOutcome> future = entry.getValue();
                    if (future.isDone()) {
                        finishedKeys.add(entry.getKey());
                        StepOutcome outcome = future.get();
                        if (outcome.success()) {
                            completed.add(entry.getKey());
                        } else {
                            failedOrSkipped.add(entry.getKey());
                            if (fatalError == null) {
                                fatalError = outcome.error();
                            }
                            if ("FAIL_WORKFLOW".equals(outcome.node().onFailure())) {
                                workflowAborted = true;
                            }
                        }
                    }
                }
                finishedKeys.forEach(inFlight::remove);

                if (workflowAborted) {
                    for (String id : pending) {
                        markStepSkipped(stepByNodeId.get(id), executionId, "Skipped after workflow failure");
                    }
                    pending.clear();
                    break;
                }

                boolean madeProgress = !toRemoveFromPending.isEmpty() || !finishedKeys.isEmpty();
                if (!inFlight.isEmpty()) {
                    Thread.sleep(50);
                } else if (!pending.isEmpty() && !madeProgress) {

                    fatalError = "Execution stalled due to unresolved dependencies";
                    break;
                }
            }

            WorkflowStatus finalStatus;
            if (cancelled.get()) {
                finalStatus = WorkflowStatus.CANCELLED;
            } else if (failedOrSkipped.isEmpty() && pending.isEmpty()) {
                finalStatus = WorkflowStatus.COMPLETED;
            } else {
                finalStatus = WorkflowStatus.FAILED;
            }
            cleanupIntermediateArtifacts(executionId);
            finishExecution(executionId, workflowId, finalStatus,
                    finalStatus == WorkflowStatus.COMPLETED ? null : fatalError);
            emitEvent(executionId, null, finalStatus == WorkflowStatus.COMPLETED ? "INFO" : "ERROR",
                    "EXECUTION_" + finalStatus.name(),
                    finalStatus == WorkflowStatus.COMPLETED ? "Workflow completed successfully"
                            : String.valueOf(fatalError),
                    null);
        } catch (Exception ex) {
            log.error("Workflow execution {} crashed", executionId, ex);
            finishExecution(executionId, workflowId, WorkflowStatus.FAILED, "Execution failed: " + ex.getMessage());
            emitEvent(executionId, null, "ERROR", "EXECUTION_FAILED", "Execution failed unexpectedly", null);
        } finally {
            cleanupIntermediateArtifacts(executionId);
            cancelFlags.remove(executionId);
            storageService.deleteRecursively(jobDir);
        }
    }

    private StepOutcome executeNode(
            Long executionId,
            UUID workspaceId,
            WorkflowPlan.PlanNode node,
            WorkflowStep stepEntity,
            Map<String, List<ToolInput>> producedOutputs,
            Path jobDir,
            Set<String> finalOutputRefs,
            AtomicBoolean cancelled) {
        WorkPilotTool tool = toolRegistry.getRequired(node.tool());
        int maxAttempts = node.retry() != null ? Math.max(1, node.retry().maxAttempts()) : 1;
        long backoffMs = node.retry() != null ? Math.max(0L, node.retry().backoffMs()) : 0L;
        int timeoutSeconds = node.timeoutSeconds() != null && node.timeoutSeconds() > 0
                ? node.timeoutSeconds()
                : defaultTimeoutSeconds;

        String lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (cancelled.get()) {
                return new StepOutcome(node, false, "Cancelled");
            }
            try {
                stepEntity.markRunning(attempt);
                stepRepository.save(stepEntity);
                emitEvent(executionId, node.id(), "INFO", "STEP_STARTED",
                        "Running " + node.tool() + " (attempt " + attempt + "/" + maxAttempts + ")", null);

                List<ToolInput> resolvedInputs = resolveInputs(workspaceId, node.inputRefs(), producedOutputs);
                Map<String, Object> params = node.params() != null ? node.params() : Map.of();
                tool.validate(resolvedInputs, params);

                // Content-addressed memoization cache check (saves CPU/RAM on repeated deterministic steps)
                boolean cacheable = stepMemoService != null && stepMemoService.isCacheable(node.tool(), params);
                String cacheKey = cacheable
                        ? stepMemoService.computeKey(node.tool(), tool.toolVersion(), params, resolvedInputs)
                        : null;
                if (cacheKey != null) {
                    var hitOpt = stepMemoService.lookupHit(workspaceId, cacheKey);
                    if (hitOpt.isPresent()) {
                        StepMemoCache hit = hitOpt.get();
                        Path cachedSource = storageService.resolvePath(hit.getOutputStorageKey());
                        StorageService.StoredObject copied = storageService.store(workspaceId, cachedSource);
                        boolean isFinal = finalOutputRefs.contains("step:" + node.id() + ".output[0]")
                                || finalOutputRefs.contains("step:" + node.id() + ".output[*]");
                        Instant now = Instant.now();
                        Artifact artifact = artifactRepository.save(new Artifact(
                                workspaceId, executionId, node.id(),
                                hit.getFileName(), hit.getMimeType(),
                                copied.sizeBytes(), copied.sha256(), copied.storageKey(),
                                isFinal, "PASSED", hit.getValidationJson(), now.plus(artifactTtl), now
                        ));
                        Path persisted = storageService.resolvePath(artifact.getStorageKey());
                        producedOutputs.put(node.id(), List.of(new ToolInput(
                                persisted, artifact.getFileName(), artifact.getMimeType(), artifact.getSizeBytes()
                        )));
                        Map<String, Object> outPayload = new LinkedHashMap<>();
                        outPayload.put("memoized", true);
                        outPayload.put("cacheKey", cacheKey.substring(0, 12));
                        outPayload.put("artifactIds", List.of(artifact.getId()));
                        stepEntity.markCompleted(toJson(outPayload), hit.getValidationJson());
                        stepRepository.save(stepEntity);
                        emitEvent(executionId, node.id(), "INFO", "CACHE_HIT",
                                node.label() + " reused cached result (0ms compute)", null);
                        return new StepOutcome(node, true, null);
                    }
                }

                Path stepDir = jobDir.resolve(node.id() + "-a" + attempt);
                Files.createDirectories(stepDir);
                ToolExecutionContext ctx = new ToolExecutionContext(resolvedInputs, params, stepDir, cancelled::get);

                Future<ToolResult> runFuture = coordinatorPool.submit(() -> tool.execute(ctx));
                ToolResult result;
                try {
                    result = runFuture.get(timeoutSeconds, TimeUnit.SECONDS);
                } catch (TimeoutException tex) {
                    runFuture.cancel(true);
                    throw new IllegalStateException("Step timed out after " + timeoutSeconds + "s");
                }

                // Declarative quality gate evaluation + automatic fallback routing (e.g. 96 DPI grayscale retry)
                List<String> gateWarnings = new ArrayList<>(result.warnings());
                List<Map<String, Object>> gateVerdicts = new ArrayList<>();
                boolean fallbackTriggered = false;
                if (qualityGateEvaluator != null && node.assertions() != null && !node.assertions().isEmpty()
                        && !result.outputs().isEmpty()) {
                    ToolOutput primary = result.outputs().get(0);
                    OutputValidator.ValidationReport primaryReport = outputValidator.validate(
                            primary.path(), primary.mimeType(), primary.metadata());
                    QualityGateEvaluator.GateResult gate = qualityGateEvaluator.evaluate(
                            node.assertions(), primary.path(), primaryReport.details());
                    gateVerdicts.addAll(gate.verdicts());

                    if (!gate.passed() && gate.failedAssertion() != null
                            && gate.failedAssertion().fallbackTool() != null
                            && !gate.failedAssertion().fallbackTool().isBlank()
                            && toolRegistry.exists(gate.failedAssertion().fallbackTool())) {
                        WorkflowPlan.AssertionSpec failedSpec = gate.failedAssertion();
                        emitEvent(executionId, node.id(), "WARN", "QUALITY_GATE_FALLBACK",
                                "Quality gate missed (" + failedSpec.description()
                                        + ") — routing to fallback " + failedSpec.fallbackTool(), null);
                        WorkPilotTool fbTool = toolRegistry.getRequired(failedSpec.fallbackTool());
                        Map<String, Object> fbParams = failedSpec.fallbackParams() != null
                                ? failedSpec.fallbackParams() : Map.of();
                        Path fbDir = jobDir.resolve(node.id() + "-fb-" + attempt);
                        Files.createDirectories(fbDir);
                        ToolExecutionContext fbCtx = new ToolExecutionContext(
                                resolvedInputs, fbParams, fbDir, cancelled::get);
                        result = fbTool.execute(fbCtx);
                        fallbackTriggered = true;
                        gateWarnings.add("Auto-fallback applied (" + failedSpec.fallbackTool() + " with stricter settings).");
                    } else if (gate.passed()) {
                        emitEvent(executionId, node.id(), "INFO", "QUALITY_GATE_PASSED",
                                node.label() + " passed " + gateVerdicts.size() + " quality gate(s)", null);
                    }
                }

                List<ToolInput> stepNextInputs = new ArrayList<>();
                List<Long> artifactIds = new ArrayList<>();
                List<Map<String, Object>> validationReports = new ArrayList<>();
                Instant now = Instant.now();

                for (int i = 0; i < result.outputs().size(); i++) {
                    ToolOutput out = result.outputs().get(i);
                    OutputValidator.ValidationReport report = outputValidator.validate(out.path(), out.mimeType(),
                            out.metadata());
                    Map<String, Object> enrichedDetails = new LinkedHashMap<>(report.details());
                    if (!gateVerdicts.isEmpty()) {
                        enrichedDetails.put("qualityGates", gateVerdicts);
                        enrichedDetails.put("fallbackApplied", fallbackTriggered);
                    }
                    validationReports.add(enrichedDetails);

                    StorageService.StoredObject stored = storageService.store(workspaceId, out.path());
                    boolean isFinal = finalOutputRefs.contains("step:" + node.id() + ".output[" + i + "]")
                            || finalOutputRefs.contains("step:" + node.id() + ".output[*]");
                    Artifact artifact = new Artifact(
                            workspaceId,
                            executionId,
                            node.id(),
                            out.fileName(),
                            out.mimeType(),
                            stored.sizeBytes(),
                            stored.sha256(),
                            stored.storageKey(),
                            isFinal,
                            report.status(),
                            toJson(enrichedDetails),
                            now.plus(artifactTtl),
                            now);
                    Artifact saved = artifactRepository.save(artifact);
                    artifactIds.add(saved.getId());

                    if (cacheKey != null && result.outputs().size() == 1 && "PASSED".equals(report.status())
                            && !fallbackTriggered && saved.getSizeBytes() <= 10_485_760L) {
                        // Store an independent copy for intermediate outputs so post-run cleanup never breaks cache hits.
                        String memoStorageKey = isFinal
                                ? saved.getStorageKey()
                                : storageService.store(workspaceId, out.path()).storageKey();
                        stepMemoService.storeSingleOutput(
                                workspaceId, cacheKey, node.tool(), tool.toolVersion(),
                                memoStorageKey, saved.getFileName(), saved.getMimeType(),
                                saved.getSizeBytes(), saved.getSha256(), toJson(enrichedDetails)
                        );
                    }

                    Path persistedPath = storageService.resolvePath(saved.getStorageKey());
                    stepNextInputs.add(new ToolInput(persistedPath, saved.getFileName(), saved.getMimeType(),
                            saved.getSizeBytes()));
                }

                producedOutputs.put(node.id(), stepNextInputs);

                Map<String, Object> outputPayload = new LinkedHashMap<>();
                outputPayload.put("summary", result.summary());
                outputPayload.put("artifactIds", artifactIds);
                outputPayload.put("warnings", gateWarnings);
                outputPayload.put("memoized", false);
                outputPayload.put("fallbackApplied", fallbackTriggered);

                stepEntity.markCompleted(toJson(outputPayload), toJson(validationReports));
                stepRepository.save(stepEntity);
                emitEvent(executionId, node.id(), gateWarnings.isEmpty() ? "INFO" : "WARN",
                        "STEP_COMPLETED",
                        gateWarnings.isEmpty()
                                ? node.label() + " completed"
                                : node.label() + " completed with warning: " + String.join(" ", gateWarnings),
                        toJson(result.summary()));
                return new StepOutcome(node, true, null);
            } catch (Exception ex) {
                Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                String rawMsg = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
                lastError = "Step '" + node.label() + "' failed: " + rawMsg;
                log.warn("Step {} (attempt {}/{}) failed: {}", node.id(), attempt, maxAttempts, rawMsg);
                if (attempt < maxAttempts && backoffMs > 0) {
                    emitEvent(executionId, node.id(), "WARN", "STEP_RETRIED",
                            "Retrying " + node.id() + " after error: " + lastError, null);
                    try {
                        Thread.sleep(backoffMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return new StepOutcome(node, false, "Interrupted");
                    }
                }
            }
        }

        stepEntity.markFailed(lastError);
        stepRepository.save(stepEntity);
        emitEvent(executionId, node.id(), "ERROR", "STEP_FAILED", node.label() + " failed: " + lastError, null);
        return new StepOutcome(node, false, lastError);
    }

    private List<ToolInput> resolveInputs(
            UUID workspaceId,
            List<String> refs,
            Map<String, List<ToolInput>> producedOutputs) {
        List<ToolInput> resolved = new ArrayList<>();
        for (String ref : refs) {
            Matcher fm = FILE_REF_PATTERN.matcher(ref);
            Matcher sm = STEP_REF_PATTERN.matcher(ref);
            if (fm.matches()) {
                long fileId = Long.parseLong(fm.group(1));
                UploadedFile file = fileService.requireReadyFile(workspaceId, fileId);
                Path path = storageService.resolvePath(file.getStorageKey());
                assertReadableNonEmpty(path, file.getOriginalName());
                resolved.add(new ToolInput(path, file.getOriginalName(), file.getDetectedMime(), file.getSizeBytes()));
            } else if (sm.matches()) {
                String nodeId = sm.group(1);
                String indexToken = sm.group(2);
                List<ToolInput> outputs = producedOutputs.getOrDefault(nodeId, List.of());
                if ("*".equals(indexToken)) {
                    for (ToolInput out : outputs) {
                        assertReadableNonEmpty(out.path(), out.fileName());
                    }
                    resolved.addAll(outputs);
                } else {
                    int idx = Integer.parseInt(indexToken);
                    if (idx >= outputs.size()) {
                        throw new IllegalStateException(
                                "Previous step '" + nodeId + "' did not produce output index " + idx);
                    }
                    ToolInput out = outputs.get(idx);
                    assertReadableNonEmpty(out.path(), out.fileName());
                    resolved.add(out);
                }
            }
        }
        return resolved;
    }

    private void assertReadableNonEmpty(Path path, String fileName) {
        try {
            if (!Files.isRegularFile(path)) {
                throw new IllegalStateException("Input file '" + fileName + "' is missing or expired.");
            }
            if (Files.size(path) == 0) {
                throw new IllegalStateException("Input file '" + fileName + "' is empty (0 bytes).");
            }
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Could not read input file '" + fileName + "'.");
        }
    }

    private void cleanupIntermediateArtifacts(Long executionId) {
        try {
            List<Artifact> all = artifactRepository.findByExecutionIdOrderByIdAsc(executionId);
            List<Artifact> intermediates = all.stream().filter(a -> !a.isFinal()).toList();
            for (Artifact intermediate : intermediates) {
                storageService.delete(intermediate.getStorageKey());
            }
            if (!intermediates.isEmpty()) {
                artifactRepository.deleteAll(intermediates);
            }
        } catch (Exception ex) {
            log.warn("Failed to clean up intermediate artifacts for execution {}: {}", executionId, ex.getMessage());
        }
    }

    private void updateExecutionRunning(Long executionId, Long workflowId) {
        Instant now = Instant.now();
        executionRepository.findById(executionId).ifPresent(exec -> {
            exec.markRunning(now);
            executionRepository.save(exec);
        });
        workflowRepository.findById(workflowId).ifPresent(wf -> {
            wf.updateStatus(WorkflowStatus.RUNNING, null);
            workflowRepository.save(wf);
        });
    }

    private void finishExecution(Long executionId, Long workflowId, WorkflowStatus status, String error) {
        Instant now = Instant.now();
        executionRepository.findById(executionId).ifPresent(exec -> {
            exec.markFinished(status, error, now);
            executionRepository.save(exec);
        });
        workflowRepository.findById(workflowId).ifPresent(wf -> {
            wf.updateStatus(status, error);
            workflowRepository.save(wf);
        });
    }

    private void markStepSkipped(WorkflowStep step, Long executionId, String reason) {
        if (step == null) {
            return;
        }
        step.markSkipped(reason);
        stepRepository.save(step);
        emitEvent(executionId, step.getNodeId(), "WARN", "STEP_SKIPPED", reason, null);
    }

    private void emitEvent(Long executionId, String stepNodeId, String level, String eventType, String message,
            String payloadJson) {
        eventRepository.save(new ExecutionEvent(executionId, stepNodeId, level, eventType, message, payloadJson));
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }

    @PreDestroy
    public void shutdown() {
        stepPool.shutdownNow();
        coordinatorPool.shutdownNow();
    }

    private record StepOutcome(WorkflowPlan.PlanNode node, boolean success, String error) {
    }
}
