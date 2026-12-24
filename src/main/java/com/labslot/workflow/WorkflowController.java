package com.labslot.workflow;

import java.util.List;
import java.util.UUID;

import com.labslot.common.RequestRateLimiter;
import com.labslot.common.WorkspaceContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class WorkflowController {

    private final WorkflowService workflowService;
    private final RequestRateLimiter rateLimiter;

    public WorkflowController(WorkflowService workflowService, RequestRateLimiter rateLimiter) {
        this.workflowService = workflowService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/workflows/plan")
    public ResponseEntity<WorkflowDtos.PlanResponse> plan(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @Valid @RequestBody WorkflowDtos.PlanWorkflowRequest request
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return ResponseEntity.status(HttpStatus.CREATED).body(workflowService.planWorkflow(workspaceId, request));
    }

    @PostMapping("/workflows")
    public ResponseEntity<WorkflowDtos.WorkflowDetailResponse> create(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @Valid @RequestBody WorkflowDtos.CreateWorkflowRequest request
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return ResponseEntity.status(HttpStatus.CREATED).body(workflowService.createWorkflow(workspaceId, request));
    }

    @PostMapping("/workflows/manual")
    public ResponseEntity<WorkflowDtos.ExecutionStatusResponse> runManual(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody WorkflowDtos.ManualToolRunRequest request,
            HttpServletRequest servletRequest
    ) {
        rateLimiter.checkRun(servletRequest);
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(workflowService.runManualTool(workspaceId, request, idempotencyKey));
    }

    @GetMapping("/workflows/{id}")
    public WorkflowDtos.WorkflowDetailResponse get(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return workflowService.getWorkflow(workspaceId, id);
    }

    @PostMapping("/workflows/{id}/execute")
    public ResponseEntity<WorkflowDtos.ExecutionStatusResponse> execute(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable Long id,
            HttpServletRequest servletRequest
    ) {
        rateLimiter.checkRun(servletRequest);
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(workflowService.executeWorkflow(workspaceId, id, idempotencyKey));
    }

    @PostMapping("/workflows/estimate")
    public ResourceBudgetEstimator.BudgetEstimate estimate(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @Valid @RequestBody WorkflowDtos.PlanWorkflowRequest request
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return workflowService.estimateWorkflow(workspaceId, request);
    }

    @PostMapping("/workflows/{id}/approve")
    public WorkflowDtos.ApprovalResponse approve(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return workflowService.approveWorkflow(workspaceId, id);
    }

    @PostMapping("/workflows/{id}/resume")
    public ResponseEntity<WorkflowDtos.ExecutionStatusResponse> resume(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id,
            HttpServletRequest servletRequest
    ) {
        rateLimiter.checkRun(servletRequest);
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(workflowService.resumeWorkflow(workspaceId, id));
    }

    @PostMapping("/workflows/{id}/cancel")
    public WorkflowDtos.ExecutionStatusResponse cancel(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return workflowService.cancelWorkflow(workspaceId, id);
    }

    @GetMapping("/workflows/{id}/status")
    public WorkflowDtos.ExecutionStatusResponse status(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return workflowService.getStatus(workspaceId, id);
    }

    @GetMapping("/history")
    public List<WorkflowDtos.HistoryItemResponse> history(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return workflowService.listHistory(workspaceId);
    }

    @DeleteMapping("/history/{id}")
    public ResponseEntity<Void> deleteHistory(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @PathVariable Long id
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        workflowService.deleteHistory(workspaceId, id);
        return ResponseEntity.noContent().build();
    }
}
