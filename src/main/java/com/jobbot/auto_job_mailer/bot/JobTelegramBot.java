package com.jobbot.auto_job_mailer.bot;

import com.jobbot.auto_job_mailer.repository.EmailQueueRepository;
import com.jobbot.auto_job_mailer.service.HuggingFaceAiService;
import com.jobbot.auto_job_mailer.service.PdfService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.GetFile;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Document;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.io.File;

@SuppressWarnings("null")
@Component
public class JobTelegramBot extends TelegramLongPollingBot {

    @Value("${telegram.bot.username}")
    private String botUsername;

    @Autowired
    private PdfService pdfService;

    @Autowired
    private HuggingFaceAiService aiService;

    @Autowired
    private EmailQueueRepository queueRepository;

    public JobTelegramBot(@Value("${telegram.bot.token}") String botToken) {
        super(botToken);
    }

    @Override
    public String getBotUsername() {
        return botUsername;
    }

    private volatile Long activeChatId;

    public Long getActiveChatId() {
        return activeChatId;
    }

    public void sendNotification(String text) {
        if (activeChatId != null) {
            sendReply(activeChatId, text);
        }
    }


    @Override
    public void onUpdateReceived(Update update) {
        if (!update.hasMessage()) return;
        long chatId = update.getMessage().getChatId();
        this.activeChatId = chatId;

        // 1. Handle Text Messages & Commands
        if (update.getMessage().hasText()) {
            String text = update.getMessage().getText().trim();

            if (text.equalsIgnoreCase("/start")) {
                sendReply(chatId, """
                        Bot is online and ready.

                        Available Actions & Commands:
                        • Send a PDF containing job descriptions and HR emails
                        • Paste a job posting text directly in this chat
                        • /status - View email queue statistics
                        • /list - View currently pending emails & selected resumes
                        • /history - View all sent applications & roles
                        • /clear - Remove pending and failed emails from the queue
                        • /reset - Wipe the entire database for a fresh start
                        """);
                return;
            }

            if (text.equalsIgnoreCase("/status")) {
                long pending = queueRepository.countByStatus("PENDING");
                long sent = queueRepository.countByStatus("SENT");
                long failed = queueRepository.countByStatus("FAILED");
                sendReply(chatId, String.format("""
                        Queue Statistics:
                        • Sent: %d
                        • Pending: %d
                        • Failed: %d
                        """, sent, pending, failed));
                return;
            }

            if (text.equalsIgnoreCase("/list")) {
                var pendingList = queueRepository.findAll().stream()
                        .filter(q -> "PENDING".equals(q.getStatus()))
                        .map(q -> "• " + q.getRecipientEmail() + " [" + q.getResumeFileName() + "]")
                        .toList();

                sendReply(chatId, pendingList.isEmpty()
                        ? "The email queue is currently empty."
                        : "Pending Email Queue (" + pendingList.size() + "):\n\n" + String.join("\n", pendingList));
                return;
            }

            if (text.equalsIgnoreCase("/history")) {
                var sentList = queueRepository.findAll().stream()
                        .filter(q -> "SENT".equals(q.getStatus()))
                        .map(q -> String.format("• %s\n  Subject: %s\n  Resume: %s",
                                q.getRecipientEmail(), q.getSubject(), q.getResumeFileName()))
                        .toList();

                if (sentList.isEmpty()) {
                    sendReply(chatId, "No applications have been sent yet.");
                } else {
                    String report = "Sent Applications (" + sentList.size() + "):\n\n" + String.join("\n\n", sentList);
                    sendReply(chatId, report.length() > 4000 ? report.substring(0, 4000) + "\n..." : report);
                }
                return;
            }

            if (text.equalsIgnoreCase("/clear")) {
                var toDelete = queueRepository.findAll().stream()
                        .filter(q -> !"SENT".equals(q.getStatus()))
                        .toList();
                queueRepository.deleteAll(toDelete);
                sendReply(chatId, "Queue cleared. Removed " + toDelete.size() + " pending/failed record(s).");
                return;
            }

            if (text.equalsIgnoreCase("/reset")) {
                queueRepository.deleteAll();
                sendReply(chatId, "Database reset complete. All email records have been cleared.");
                return;
            }

            // Process pasted job text (runs ONLY if none of the commands above matched)
            sendReply(chatId, "Analyzing the text and extracting HR email addresses...");
            int queued = aiService.processJobTextAndQueueEmails(text);
            sendReply(chatId, queued > 0
                    ? queued + " new application(s) added to the queue. Resumes will be dispatched at safe intervals."
                    : "No new valid HR email addresses were found, or they have already been queued/sent.");
            return;
        }



        // 2. Handle Uploaded PDF Documents
        if (update.getMessage().hasDocument()) {
            Document doc = update.getMessage().getDocument();
            String fileName = doc.getFileName();

            if (fileName == null || !fileName.toLowerCase().endsWith(".pdf")) {
                sendReply(chatId, "Invalid file format. Please upload a PDF document only.");
                return;
            }

            sendReply(chatId, "Downloading and scanning '" + fileName + "'...");
            File tempPdf = null;
            try {
                GetFile getFile = new GetFile(doc.getFileId());
                org.telegram.telegrambots.meta.api.objects.File tgFile = execute(getFile);
                tempPdf = downloadFile(tgFile);

                String pdfText = pdfService.extractTextFromFile(tempPdf);
                int queued = aiService.processJobTextAndQueueEmails(pdfText);

                sendReply(chatId, queued > 0
                        ? "Scan complete. Extracted " + queued + " new HR email(s) and added them to the queue."
                        : "Scan complete, but no new valid HR email addresses were found in this PDF.");
            } catch (Exception e) {
                sendReply(chatId, "Failed to process the PDF: " + e.getMessage());
            } finally {
                if (tempPdf != null && tempPdf.exists()) {
                    tempPdf.delete();
                }
            }
        }
    }

    private void sendReply(long chatId, String text) {
        try {
            execute(new SendMessage(String.valueOf(chatId), text));
        } catch (Exception e) {
            System.err.println("Telegram Reply Error: " + e.getMessage());
        }
    }
}
