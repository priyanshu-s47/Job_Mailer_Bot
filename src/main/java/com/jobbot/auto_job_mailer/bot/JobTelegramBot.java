package com.jobbot.auto_job_mailer.bot;

import com.jobbot.auto_job_mailer.entity.EmailQueue;
import com.jobbot.auto_job_mailer.repository.EmailQueueRepository;
import com.jobbot.auto_job_mailer.service.HuggingFaceAiService;
import com.jobbot.auto_job_mailer.service.NaukriProfileService;
import com.jobbot.auto_job_mailer.service.PdfService;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.GetFile;
import org.telegram.telegrambots.meta.api.methods.commands.SetMyCommands;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Document;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.commands.BotCommand;
import org.telegram.telegrambots.meta.api.objects.commands.scope.BotCommandScopeDefault;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@SuppressWarnings("null")
@Component
public class JobTelegramBot extends TelegramLongPollingBot {

    @Value("${telegram.bot.username}")
    private String botUsername;

    @Value("${TELEGRAM_ADMIN_CHAT_ID:}")
    private String adminChatIdEnv;

    @Autowired
    private PdfService pdfService;

    @Autowired
    private HuggingFaceAiService aiService;

    @Autowired
    private EmailQueueRepository queueRepository;

    @Lazy
    @Autowired
    private NaukriProfileService naukriProfileService;

    private volatile Long activeChatId;

    public JobTelegramBot(@Value("${telegram.bot.token}") String botToken) {
        super(botToken);
    }

    @PostConstruct
    public void initBot() {
        if (adminChatIdEnv != null && !adminChatIdEnv.isBlank()) {
            try {
                this.activeChatId = Long.parseLong(adminChatIdEnv.trim());
            } catch (NumberFormatException ignored) {
            }
        }

        try {
            List<BotCommand> commands = List.of(
                new BotCommand("start", "Show all commands & bot status"),
                new BotCommand("status", "View Sent, Pending & Failed counts"),
                new BotCommand("list", "View all pending emails in queue"),
                new BotCommand("history", "View ALL sent emails & subjects"),
                new BotCommand("failed", "View ALL failed emails"),
                new BotCommand("retry", "Re-queue all failed emails to send again"),
                new BotCommand("naukri", "Manually trigger Naukri profile & resume update"),
                new BotCommand("clear", "Delete pending & failed items from queue"),
                new BotCommand("reset", "Wipe entire database for a fresh start")
            );
            execute(new SetMyCommands(commands, new BotCommandScopeDefault(), null));
        } catch (Exception e) {
            System.err.println("Failed to register Telegram menu commands: " + e.getMessage());
        }
    }

    @Override
    public String getBotUsername() {
        return botUsername;
    }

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

            switch (text.toLowerCase()) {
                case "/start", "/help" -> sendStartMenu(chatId);
                case "/status" -> sendQueueStatus(chatId);
                case "/list" -> sendPendingList(chatId);
                case "/history" -> sendHistory(chatId);
                case "/failed" -> sendFailedList(chatId);
                case "/retry" -> retryFailedEmails(chatId);
                case "/clear" -> clearPendingQueue(chatId);
                case "/reset" -> resetDatabase(chatId);
                case "/naukri" -> triggerManualNaukriUpdate(chatId);
                default -> processJobDescriptionText(chatId, text);
            }
            return;
        }

        // 2. Handle Uploaded PDF Documents
        if (update.getMessage().hasDocument()) {
            processUploadedPdf(chatId, update.getMessage().getDocument());
        }
    }

    private void sendStartMenu(long chatId) {
        sendReply(chatId, """
                🤖 *Auto Job Mailer & Naukri Bot is Online!*

                📥 *Apply to Jobs:*
                • Send a *PDF* containing job descriptions & HR emails
                • Or paste any *job posting text* directly here

                📊 *Tracking & Queue Commands:*
                • /status — View Sent, Pending & Failed summary
                • /list — View all currently pending emails
                • /history — View *ALL* sent emails & roles
                • /failed — View *ALL* failed emails
                • /retry — Move all failed emails back to Pending
                • /clear — Remove pending & failed items
                • /reset — Wipe entire database for a fresh start

                🚀 *Naukri Profile Automation:*
                • /naukri — Update Naukri profile & resume right now
                • _Auto-Schedule:_ Runs automatically every day between *9:02 AM – 9:54 AM IST* (no command needed).
                """);
    }

    private void sendQueueStatus(long chatId) {
        long pending = queueRepository.countByStatus("PENDING");
        long sent = queueRepository.countByStatus("SENT");
        long failed = queueRepository.countByStatus("FAILED");
        long total = pending + sent + failed;

        sendReply(chatId, String.format("""
                📊 *Application Queue Statistics*
                ━━━━━━━━━━━━━━━━━━
                ✅ *Sent:* %d
                ⏳ *Pending:* %d
                ❌ *Failed:* %d
                📦 *Total Tracked:* %d
                """, sent, pending, failed, total));
    }

    private void sendPendingList(long chatId) {
        List<EmailQueue> pendingItems = queueRepository.findAll().stream()
                .filter(q -> "PENDING".equalsIgnoreCase(q.getStatus()))
                .toList();

        if (pendingItems.isEmpty()) {
            sendReply(chatId, "📭 The pending email queue is currently empty.");
            return;
        }

        List<String> lines = new ArrayList<>();
        for (int i = 0; i < pendingItems.size(); i++) {
            EmailQueue q = pendingItems.get(i);
            lines.add(String.format("%d. `%s`\n   📄 Resume: *%s*", (i + 1), q.getRecipientEmail(), q.getResumeFileName()));
        }

        sendLongMessage(chatId, "⏳ *Pending Email Queue (" + pendingItems.size() + "):*\n\n", lines);
    }

    private void sendHistory(long chatId) {
        List<EmailQueue> sentItems = queueRepository.findAll().stream()
                .filter(q -> "SENT".equalsIgnoreCase(q.getStatus()))
                .toList();

        if (sentItems.isEmpty()) {
            sendReply(chatId, "📭 No applications have been sent yet.");
            return;
        }

        List<String> lines = new ArrayList<>();
        for (int i = 0; i < sentItems.size(); i++) {
            EmailQueue q = sentItems.get(i);
            lines.add(String.format("%d. ✅ `%s`\n   📌 *Subject:* %s\n   📄 *Resume:* %s",
                    (i + 1), q.getRecipientEmail(), q.getSubject(), q.getResumeFileName()));
        }

        sendLongMessage(chatId, "📜 *All Sent Applications (" + sentItems.size() + "):*\n\n", lines);
    }

    private void sendFailedList(long chatId) {
        List<EmailQueue> failedItems = queueRepository.findAll().stream()
                .filter(q -> "FAILED".equalsIgnoreCase(q.getStatus()))
                .toList();

        if (failedItems.isEmpty()) {
            sendReply(chatId, "🎉 Zero failed emails! Everything is clean.");
            return;
        }

        List<String> lines = new ArrayList<>();
        for (int i = 0; i < failedItems.size(); i++) {
            EmailQueue q = failedItems.get(i);
            lines.add(String.format("%d. ❌ `%s`\n   📌 *Subject:* %s\n   📄 *Resume:* %s",
                    (i + 1), q.getRecipientEmail(), q.getSubject(), q.getResumeFileName()));
        }

        sendLongMessage(chatId, "⚠️ *All Failed Applications (" + failedItems.size() + "):*\n_(Use /retry to re-queue all failed emails)_\n\n", lines);
    }

    private void retryFailedEmails(long chatId) {
        List<EmailQueue> failedItems = queueRepository.findAll().stream()
                .filter(q -> "FAILED".equalsIgnoreCase(q.getStatus()))
                .toList();

        if (failedItems.isEmpty()) {
            sendReply(chatId, "ℹ️ There are no failed emails to retry.");
            return;
        }

        for (EmailQueue item : failedItems) {
            item.setStatus("PENDING");
        }
        queueRepository.saveAll(failedItems);
        sendReply(chatId, "🔄 Moved *" + failedItems.size() + "* failed email(s) back to *PENDING* queue. They will be sent automatically.");
    }

    private void clearPendingQueue(long chatId) {
        var toDelete = queueRepository.findAll().stream()
                .filter(q -> !"SENT".equalsIgnoreCase(q.getStatus()))
                .toList();
        queueRepository.deleteAll(toDelete);
        sendReply(chatId, "🧹 Queue cleared. Removed *" + toDelete.size() + "* pending/failed record(s).");
    }

    private void resetDatabase(long chatId) {
        queueRepository.deleteAll();
        sendReply(chatId, "⚠️ Database reset complete. All email records have been cleared.");
    }

    private void triggerManualNaukriUpdate(long chatId) {
        sendReply(chatId, "🚀 Starting manual Naukri profile update & uploading `fullstack_resume.pdf`...\n⏳ Please wait ~15–20 seconds.");
        CompletableFuture.runAsync(() -> {
            String result = naukriProfileService.updateNaukriFullStackProfile();
            sendReply(chatId, result);
        });
    }

    private void processJobDescriptionText(long chatId, String text) {
        sendReply(chatId, "🔍 Analyzing text & filtering eligible fresher/matching HR emails...");
        int queued = aiService.processJobTextAndQueueEmails(text);
        sendReply(chatId, queued > 0
                ? "✅ Added *" + queued + "* new application(s) to the queue. Resumes will be dispatched at safe intervals."
                : "ℹ️ No new eligible fresher or high-skill-match HR emails were found.");
    }

    private void processUploadedPdf(long chatId, Document doc) {
        String fileName = doc.getFileName();
        if (fileName == null || !fileName.toLowerCase().endsWith(".pdf")) {
            sendReply(chatId, "⚠️ Invalid file format. Please upload a PDF document only.");
            return;
        }

        sendReply(chatId, "📄 Downloading and scanning `" + fileName + "`...");
        File tempPdf = null;
        try {
            GetFile getFile = new GetFile(doc.getFileId());
            org.telegram.telegrambots.meta.api.objects.File tgFile = execute(getFile);
            tempPdf = downloadFile(tgFile);

            String pdfText = pdfService.extractTextFromFile(tempPdf);
            int queued = aiService.processJobTextAndQueueEmails(pdfText);

            sendReply(chatId, queued > 0
                    ? "✅ Scan complete! Extracted *" + queued + "* eligible HR email(s) and added to queue."
                    : "ℹ️ Scan complete, but no new eligible fresher/matching HR emails were found.");
        } catch (Exception e) {
            sendReply(chatId, "❌ Failed to process the PDF: " + e.getMessage());
        } finally {
            if (tempPdf != null && tempPdf.exists()) {
                tempPdf.delete();
            }
        }
    }

    private void sendLongMessage(long chatId, String header, List<String> entries) {
        StringBuilder chunk = new StringBuilder(header);
        for (String entry : entries) {
            if (chunk.length() + entry.length() + 2 > 3800) {
                sendReply(chatId, chunk.toString());
                chunk = new StringBuilder();
            }
            chunk.append(entry).append("\n\n");
        }
        if (!chunk.isEmpty()) {
            sendReply(chatId, chunk.toString().trim());
        }
    }

    private void sendReply(long chatId, String text) {
        try {
            SendMessage message = new SendMessage(String.valueOf(chatId), text);
            message.setParseMode("Markdown");
            execute(message);
        } catch (Exception e) {
            try {
                execute(new SendMessage(String.valueOf(chatId), text));
            } catch (Exception ex) {
                System.err.println("Telegram Reply Error: " + ex.getMessage());
            }
        }
    }
}
