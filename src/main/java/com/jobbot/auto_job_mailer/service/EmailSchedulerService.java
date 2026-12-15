package com.jobbot.auto_job_mailer.service;

import com.jobbot.auto_job_mailer.entity.EmailQueue;
import com.jobbot.auto_job_mailer.repository.EmailQueueRepository;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Random;

@SuppressWarnings("null")
@Service
public class EmailSchedulerService {
    @Autowired
    private EmailQueueRepository queueRepository;

    @Autowired
    private JavaMailSender mailSender;

    private final Random random = new Random();

    // App start hone ke 5 second baad hi check karega, aur phir har 1 minute (60,000 ms) mein chalega
    @Scheduled(initialDelay = 5000, fixedDelay = 60000)
    public void processEmailQueue() {
        System.out.println("[Scheduler] Checking pending emails in queue...");
        Optional<EmailQueue> pendingEmailOpt = queueRepository.findFirstByStatusOrderByCreatedAtAsc("PENDING");
        if (pendingEmailOpt.isEmpty()) return;

        EmailQueue emailTask = pendingEmailOpt.get();
        System.out.println("[Scheduler] Found pending email for: " + emailTask.getRecipientEmail());

        try {
            int randomDelayMs = (5 + random.nextInt(15)) * 1000; // 5 to 20 sec delay for testing
            Thread.sleep(randomDelayMs);

            sendEmailWithAttachment(emailTask);

            emailTask.setStatus("SENT");
            emailTask.setSentAt(LocalDateTime.now());
            queueRepository.save(emailTask);
            System.out.println("[Scheduler] SUCCESS! Sent resume to: " + emailTask.getRecipientEmail());

        } catch (Exception e) {
            emailTask.setStatus("FAILED");
            queueRepository.save(emailTask);
            System.err.println("[Scheduler] FAILED to send email: " + e.getMessage());
            e.printStackTrace();
        }
    }


    private void sendEmailWithAttachment (EmailQueue emailTask) throws Exception {
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true);

        helper.setTo(emailTask.getRecipientEmail());
        helper.setSubject(emailTask.getSubject());
        helper.setText(emailTask.getBody());

        String chosenResume = emailTask.getResumeFileName();
        ClassPathResource resumeFile = new ClassPathResource("resumes/" + chosenResume);
        helper.addAttachment("Priyanshu_Sharma_Resume.pdf", resumeFile);

        mailSender.send(message);
    }
}
