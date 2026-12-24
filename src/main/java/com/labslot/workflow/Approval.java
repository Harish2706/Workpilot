package com.labslot.workflow;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "approvals")
public class Approval {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workflow_id", nullable = false)
    private Long workflowId;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 24)
    private String decision;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Approval() {
    }

    public Approval(Long workflowId, UUID workspaceId, String decision, Instant createdAt) {
        this.workflowId = workflowId;
        this.workspaceId = workspaceId;
        this.decision = decision;
        this.createdAt = createdAt;
    }

    public void decide(String decision, Instant decidedAt) {
        this.decision = decision;
        this.decidedAt = decidedAt;
    }

    public Long getId() { return id; }
    public Long getWorkflowId() { return workflowId; }
    public UUID getWorkspaceId() { return workspaceId; }
    public String getDecision() { return decision; }
    public Instant getDecidedAt() { return decidedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
