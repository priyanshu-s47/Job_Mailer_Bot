package com.jobbot.auto_job_mailer.repository;

import com.jobbot.auto_job_mailer.entity.EmailQueue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface EmailQueueRepository extends JpaRepository<EmailQueue, Long> {

// Fetch the oldest pending email in the queue
Optional<EmailQueue> findFirstByStatusOrderByCreatedAtAsc(String status);

// Check if an email has already been queued or sent to avoid duplicates
boolean existsByRecipientEmail(String recipientEmail);

long countByStatus(String status);

}
