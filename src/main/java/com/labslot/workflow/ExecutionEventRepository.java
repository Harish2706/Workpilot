package com.labslot.workflow;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ExecutionEventRepository extends JpaRepository<ExecutionEvent, Long> {

    List<ExecutionEvent> findByExecutionIdOrderByCreatedAtAsc(Long executionId);
}
