package com.labslot.workflow;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "workflow_executions")
public class WorkflowExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workflow_id", nullable = false)
    private Long workflowId;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkflowStatus status;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected WorkflowExecution() {
    }

    public WorkflowExecution(Long workflowId, UUID workspaceId, String idempotencyKey, Instant now) {
        this.workflowId = workflowId;
        this.workspaceId = workspaceId;
        this.idempotencyKey = idempotencyKey;
        this.status = WorkflowStatus.QUEUED;
        this.createdAt = now;
    }

    public void markRunning(Instant now) {
        this.status = WorkflowStatus.RUNNING;
        this.startedAt = now;
    }

    public void markFinished(WorkflowStatus finalStatus, String errorMessage, Instant now) {
        this.status = finalStatus;
        this.errorMessage = errorMessage;
        this.finishedAt = now;
        if (this.startedAt != null) {
            this.durationMs = Math.max(0L, now.toEpochMilli() - this.startedAt.toEpochMilli());
        }
    }

    public Long getId() { return id; }
    public Long getWorkflowId() { return workflowId; }
    public UUID getWorkspaceId() { return workspaceId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public WorkflowStatus getStatus() { return status; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public Long getDurationMs() { return durationMs; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getCreatedAt() { return createdAt; }
}
