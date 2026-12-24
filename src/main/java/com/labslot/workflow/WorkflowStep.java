package com.labslot.workflow;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "workflow_steps")
public class WorkflowStep {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "execution_id", nullable = false)
    private Long executionId;

    @Column(name = "node_id", nullable = false, length = 64)
    private String nodeId;

    @Column(name = "step_order", nullable = false)
    private int stepOrder;

    @Column(name = "tool_name", nullable = false, length = 64)
    private String toolName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "depends_on_json", nullable = false, columnDefinition = "jsonb")
    private String dependsOnJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_json", nullable = false, columnDefinition = "jsonb")
    private String inputJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "output_json", columnDefinition = "jsonb")
    private String outputJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "validation_json", columnDefinition = "jsonb")
    private String validationJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private StepStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    protected WorkflowStep() {
    }

    public WorkflowStep(
            Long executionId,
            String nodeId,
            int stepOrder,
            String toolName,
            String dependsOnJson,
            String inputJson,
            int maxAttempts
    ) {
        this.executionId = executionId;
        this.nodeId = nodeId;
        this.stepOrder = stepOrder;
        this.toolName = toolName;
        this.dependsOnJson = dependsOnJson;
        this.inputJson = inputJson;
        this.status = StepStatus.PENDING;
        this.attemptCount = 0;
        this.maxAttempts = Math.max(1, maxAttempts);
    }

    public void markRunning(int attempt) {
        this.status = StepStatus.RUNNING;
        this.attemptCount = attempt;
        this.startedAt = Instant.now();
    }

    public void markCompleted(String outputJson, String validationJson) {
        this.status = StepStatus.COMPLETED;
        this.outputJson = outputJson;
        this.validationJson = validationJson;
        this.finishedAt = Instant.now();
        this.errorMessage = null;
    }

    public void markFailed(String errorMessage) {
        this.status = StepStatus.FAILED;
        this.errorMessage = errorMessage;
        this.finishedAt = Instant.now();
    }

    public void markSkipped(String reason) {
        this.status = StepStatus.SKIPPED;
        this.errorMessage = reason;
        this.finishedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getExecutionId() { return executionId; }
    public String getNodeId() { return nodeId; }
    public int getStepOrder() { return stepOrder; }
    public String getToolName() { return toolName; }
    public String getDependsOnJson() { return dependsOnJson; }
    public String getInputJson() { return inputJson; }
    public String getOutputJson() { return outputJson; }
    public String getValidationJson() { return validationJson; }
    public StepStatus getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public int getMaxAttempts() { return maxAttempts; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public String getErrorMessage() { return errorMessage; }
}
