package com.jobbot.auto_job_mailer.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity
@Data
@Table(name = "email_queue")
public class EmailQueue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String recipientEmail;

    @Column (nullable = false)
    private String subject;

    @Column (columnDefinition = "TEXT", nullable = false)
    private String body;

    //backend_resume.pdf (for Backend, Full-Stack, Testing/QA  OR frontend_resume.pdf
    @Column(nullable = false)
    private String resumeFileName = "backend_resume.pdf";

    //Status : PENDING, SENT, FAILED
    @Column(nullable = false)
    private String status = "PENDING";

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime sentAt;

}
