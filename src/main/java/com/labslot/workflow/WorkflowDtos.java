package com.labslot.workflow;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public final class WorkflowDtos {

    private WorkflowDtos() {
    }

    public record PlanWorkflowRequest(
            @NotBlank(message = "prompt is required")
            String prompt,
            @NotEmpty(message = "At least one fileId is required")
            List<Long> fileIds
    ) {
    }

    public record CreateWorkflowRequest(
            String title,
            String prompt,
            @NotNull(message = "plan is required")
            WorkflowPlan plan
    ) {
    }

    public record PlanResponse(
            Long workflowId,
            WorkflowStatus status,
            WorkflowPlan plan,
            ResourceBudgetEstimator.BudgetEstimate budget
    ) {
        public PlanResponse(Long workflowId, WorkflowStatus status, WorkflowPlan plan) {
            this(workflowId, status, plan, null);
        }
    }

    public record ApprovalResponse(
            Long approvalId,
            Long workflowId,
            String decision,
            Instant decidedAt
    ) {
    }

    public record StepStatusView(
            String nodeId,
            int stepOrder,
            String toolName,
            String label,
            StepStatus status,
            int attemptCount,
            int maxAttempts,
            Instant startedAt,
            Instant finishedAt,
            String errorMessage,
            JsonNode output,
            JsonNode validation
    ) {
    }

    public record EventView(
            String stepNodeId,
            String level,
            String eventType,
            String message,
            Instant createdAt
    ) {
    }

    public record ExecutionStatusResponse(
            Long workflowId,
            Long executionId,
            String title,
            WorkflowStatus status,
            Instant startedAt,
            Instant finishedAt,
            Long durationMs,
            String errorMessage,
            List<StepStatusView> steps,
            List<EventView> events,
            List<com.labslot.artifact.ArtifactResponse> artifacts
    ) {
    }

    public record WorkflowDetailResponse(
            Long id,
            String title,
            String promptText,
            String plannerSource,
            String schemaVersion,
            WorkflowStatus status,
            boolean requiresApproval,
            WorkflowPlan plan,
            Long latestExecutionId,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record HistoryItemResponse(
            Long workflowId,
            String title,
            String promptText,
            WorkflowStatus status,
            Long latestExecutionId,
            Long durationMs,
            int artifactCount,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record ManualToolRunRequest(
            @NotBlank(message = "toolName is required")
            String toolName,
            @NotEmpty(message = "At least one fileId is required")
            List<Long> fileIds,
            Map<String, Object> params
    ) {
    }
}
