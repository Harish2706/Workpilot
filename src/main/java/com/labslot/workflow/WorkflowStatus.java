package com.labslot.workflow;

public enum WorkflowStatus {
    CREATED,
    PLANNING,
    WAITING_FOR_APPROVAL,
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}
