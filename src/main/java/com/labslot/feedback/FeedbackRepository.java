package com.labslot.feedback;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackRepository extends JpaRepository<Feedback, Long> {

    List<Feedback> findTop200ByOrderByCreatedAtDesc();

    List<Feedback> findTop200ByArchivedFalseOrderByCreatedAtDesc();
}
