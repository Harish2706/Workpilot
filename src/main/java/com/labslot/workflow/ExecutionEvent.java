package com.labslot.workflow;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "execution_events")
public class ExecutionEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "execution_id", nullable = false)
    private Long executionId;

    @Column(name = "step_node_id", length = 64)
    private String stepNodeId;

    @Column(nullable = false, length = 16)
    private String level;

    @Column(name = "event_type", nullable = false, length = 40)
    private String eventType;

    @Column(nullable = false, columnDefinition = "text")
    private String message;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload_json", columnDefinition = "jsonb")
    private String payloadJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ExecutionEvent() {
    }

    public ExecutionEvent(Long executionId, String stepNodeId, String level, String eventType, String message, String payloadJson) {
        this.executionId = executionId;
        this.stepNodeId = stepNodeId;
        this.level = level;
        this.eventType = eventType;
        this.message = message;
        this.payloadJson = payloadJson;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getExecutionId() { return executionId; }
    public String getStepNodeId() { return stepNodeId; }
    public String getLevel() { return level; }
    public String getEventType() { return eventType; }
    public String getMessage() { return message; }
    public String getPayloadJson() { return payloadJson; }
    public Instant getCreatedAt() { return createdAt; }
}
