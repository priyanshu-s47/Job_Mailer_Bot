package com.jobbot.auto_job_mailer.service;

import com.jobbot.auto_job_mailer.bot.JobTelegramBot;
import com.jobbot.auto_job_mailer.entity.EmailQueue;
import com.jobbot.auto_job_mailer.repository.EmailQueueRepository;
import org.json.JSONObject;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.Random;

@SuppressWarnings("null")
@Service
public class EmailSchedulerService {

    private final EmailQueueRepository queueRepository;
    private final JobTelegramBot telegramBot;
    private final HttpClient httpClient;
    private final Random random = new Random();

    public EmailSchedulerService(EmailQueueRepository queueRepository, @Lazy JobTelegramBot telegramBot) {
        this.queueRepository = queueRepository;
        this.telegramBot = telegramBot;
        this.httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .build();
    }
        @Scheduled(initialDelay = 10000, fixedDelay = 180000)
    public void processEmailQueue() {
        Optional<EmailQueue> pendingEmailOpt = queueRepository.findFirstByStatusOrderByCreatedAtAsc("PENDING");
        if (pendingEmailOpt.isEmpty()) return;

        EmailQueue emailTask = pendingEmailOpt.get();

        try {
            int randomDelayMs = (10 + random.nextInt(31)) * 1000;
            Thread.sleep(randomDelayMs);

            sendViaGoogleWebhook(emailTask);

            emailTask.setStatus("SENT");
            emailTask.setSentAt(LocalDateTime.now());
            queueRepository.save(emailTask);
            System.out.println("[Scheduler] SUCCESS! Sent to: " + emailTask.getRecipientEmail());

            // Check if queue is now empty (handles both 1-email and 100-email batches!)
            long remaining = queueRepository.countByStatus("PENDING");
            if (remaining == 0) {
                long totalSent = queueRepository.countByStatus("SENT");
                long totalFailed = queueRepository.countByStatus("FAILED");
                telegramBot.sendNotification(
                    "Batch Dispatch Complete!\n" +
                    "• Total Sent: " + totalSent + "\n" +
                    "• Total Failed: " + totalFailed + "\n" +
                    "Use /history to view details."
                );
            }

        } catch (Exception e) {
            emailTask.setStatus("FAILED");
            queueRepository.save(emailTask);
            System.err.println("[Scheduler] FAILED for " + emailTask.getRecipientEmail() + ": " + e.getMessage());

            telegramBot.sendNotification(
                "Email Failed for: " + emailTask.getRecipientEmail() + "\n" +
                "Reason: " + e.getMessage()
            );
        }
    }

    private void sendViaGoogleWebhook(EmailQueue emailTask) throws Exception {
        String webhookUrl = System.getenv("GMAIL_WEBHOOK_URL");
        if (webhookUrl == null || webhookUrl.isBlank()) {
            throw new IllegalStateException("GMAIL_WEBHOOK_URL environment variable is missing!");
        }

        ClassPathResource resumeResource = new ClassPathResource("resumes/" + emailTask.getResumeFileName());
        String base64Pdf = Base64.getEncoder().encodeToString(resumeResource.getInputStream().readAllBytes());

        JSONObject payload = new JSONObject()
                .put("to", emailTask.getRecipientEmail())
                .put("subject", emailTask.getSubject())
                .put("body", emailTask.getBody())
                .put("pdfBase64", base64Pdf);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(webhookUrl.trim()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200 || !response.body().contains("SUCCESS")) {
            throw new RuntimeException("Webhook error (" + response.statusCode() + "): " + response.body());
        }
    }
}
