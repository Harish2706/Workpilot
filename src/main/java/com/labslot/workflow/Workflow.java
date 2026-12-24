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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "workflows")
public class Workflow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "prompt_text", nullable = false, columnDefinition = "text")
    private String promptText;

    @Column(name = "planner_source", nullable = false, length = 40)
    private String plannerSource;

    @Column(name = "schema_version", nullable = false, length = 16)
    private String schemaVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "plan_json", nullable = false, columnDefinition = "jsonb")
    private String planJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "plan_rationale", nullable = false, columnDefinition = "jsonb")
    private String planRationale = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "slot_metadata", nullable = false, columnDefinition = "jsonb")
    private String slotMetadata = "[]";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkflowStatus status;

    @Column(name = "requires_approval", nullable = false)
    private boolean requiresApproval;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Workflow() {
    }

    public Workflow(
            UUID workspaceId,
            String title,
            String promptText,
            String plannerSource,
            String schemaVersion,
            String planJson,
            WorkflowStatus status,
            boolean requiresApproval,
            Instant now
    ) {
        this.workspaceId = workspaceId;
        this.title = title;
        this.promptText = promptText;
        this.plannerSource = plannerSource;
        this.schemaVersion = schemaVersion;
        this.planJson = planJson;
        this.status = status;
        this.requiresApproval = requiresApproval;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updatePlanExplainability(String planRationale, String slotMetadata) {
        this.planRationale = planRationale != null ? planRationale : "[]";
        this.slotMetadata = slotMetadata != null ? slotMetadata : "[]";
        this.updatedAt = Instant.now();
    }

    public void updateStatus(WorkflowStatus status, String errorMessage) {
        this.status = status;
        this.errorMessage = errorMessage;
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public UUID getWorkspaceId() { return workspaceId; }
    public String getTitle() { return title; }
    public String getPromptText() { return promptText; }
    public String getPlannerSource() { return plannerSource; }
    public String getSchemaVersion() { return schemaVersion; }
    public String getPlanJson() { return planJson; }
    public String getPlanRationale() { return planRationale; }
    public String getSlotMetadata() { return slotMetadata; }
    public WorkflowStatus getStatus() { return status; }
    public boolean isRequiresApproval() { return requiresApproval; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
