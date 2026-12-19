package com.jobbot.auto_job_mailer.service;

import com.jobbot.auto_job_mailer.bot.JobTelegramBot;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.LoadState;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class NaukriProfileService {

    @Value("${NAUKRI_SESSION_JSON:}")
    private String naukriSessionJson;

    @Value("${FULLSTACK_RESUME_BASE64:}")
    private String fullstackResumeBase64;

    @Autowired
    private ResourceLoader resourceLoader;

    @Lazy
    @Autowired
    private JobTelegramBot telegramBot;

    private static final String SAVED_RESUME_PATH = "/app/data/fullstack_resume.pdf";

    private static final String FULLSTACK_HEADLINE =
        "MCA 2026 | Full-Stack Software Engineer | Java, Spring Boot, Microservices, React.js, Next.js, REST APIs, MySQL, PostgreSQL, Docker | Immediate Joiner";

    @Scheduled(cron = "0 0 9 * * *", zone = "Asia/Kolkata")
    public void scheduleDailyNaukriRefresh() {
        int randomMinutes = ThreadLocalRandom.current().nextInt(1, 54) + 1;
        long randomDelayMs = randomMinutes * 60_000L;

        System.out.println("[Naukri Scheduler] Triggered at 9:00 AM IST. Waiting "
            + randomMinutes + " mins (" + randomDelayMs + " ms) before updating...");

        CompletableFuture.runAsync(() -> {
            try {
                Thread.sleep(randomDelayMs);
                String status = updateNaukriFullStackProfile();
                telegramBot.sendNotification("⏰ *Daily Auto-Update Report:*\n" + status);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.err.println("[Naukri Scheduler] Sleep interrupted: " + e.getMessage());
            }
        });
    }

    public String saveUploadedFullStackResume(InputStream pdfStream) {
        try {
            Path targetPath = Paths.get(SAVED_RESUME_PATH);
            if (targetPath.getParent() != null) {
                Files.createDirectories(targetPath.getParent());
            }
            Files.copy(pdfStream, targetPath, StandardCopyOption.REPLACE_EXISTING);
            return "✅ Saved `fullstack_resume.pdf` securely for Naukri updates! Now run /naukri to update your profile immediately.";
        } catch (Exception e) {
            return "❌ Failed to save `fullstack_resume.pdf`: " + e.getMessage();
        }
    }

    public String updateNaukriFullStackProfile() {
        if (naukriSessionJson == null || naukriSessionJson.isBlank()) {
            return "❌ *Error:* `NAUKRI_SESSION_JSON` environment variable is missing on Render!";
        }

        Path tempAuthFile = null;
        Path tempResumeFile = null;

        try {
            tempAuthFile = Files.createTempFile("naukri-auth-", ".json");
            Files.writeString(tempAuthFile, naukriSessionJson);

            tempResumeFile = resolveFullStackResume();
            if (tempResumeFile == null) {
                return "❌ *Error:* `fullstack_resume.pdf` not found! Send your `fullstack_resume.pdf` file directly in this Telegram chat once, and I will save it automatically.";
            }

            if (Files.exists(Paths.get("/app/playwright-driver"))) {
                System.setProperty("playwright.cli.dir", "/app/playwright-driver");
            }

            Playwright.CreateOptions createOptions = new Playwright.CreateOptions()
                .setEnv(Map.of(
                    "PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1",
                    "PLAYWRIGHT_BROWSERS_PATH", "/ms-playwright"
                ));

            try (Playwright playwright = Playwright.create(createOptions);
                 Browser browser = playwright.chromium().launch(
                     new BrowserType.LaunchOptions()
                         .setHeadless(true)
                         .setArgs(List.of(
                             "--no-sandbox",
                             "--disable-dev-shm-usage",
                             "--disable-gpu",
                             "--single-process",
                             "--no-zygote"
                         ))
                 );
                 BrowserContext context = browser.newContext(
                     new Browser.NewContextOptions()
                         .setStorageStatePath(tempAuthFile)
                         .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                 )) {

                Page page = context.newPage();
                page.navigate("https://www.naukri.com/mnjuser/profile");
                page.waitForLoadState(LoadState.DOMCONTENTLOADED);
                humanDelay(3000, 5000);

                if (page.url().contains("nlogin/login")) {
                    return "⚠️ *Alert:* Naukri session expired! Please regenerate `naukri-auth.json` and update `NAUKRI_SESSION_JSON` on Render.";
                }

                // Upload ONLY fullstack_resume.pdf
                Locator fileInput = page.locator("input[type='file']#attachCV, input[type='file']").first();
                fileInput.setInputFiles(tempResumeFile);
                humanDelay(4000, 6000);

                // Refresh Resume Headline for recruiter search boost
                Locator editHeadlineBtn = page.locator("#lazyResumeHead .edit, .resumeHeadline .edit").first();
                if (editHeadlineBtn.isVisible()) {
                    editHeadlineBtn.click();
                    humanDelay(1500, 2500);

                    Locator headlineTextarea = page.locator("#resumeHeadlineTxt, textarea[id*='Headline']").first();
                    headlineTextarea.fill("");
                    humanDelay(500, 1000);
                    headlineTextarea.fill(FULLSTACK_HEADLINE);
                    humanDelay(1000, 2000);

                    page.locator("button:has-text('Save')").first().click();
                    humanDelay(2500, 4000);
                }

                String timeNow = LocalTime.now(ZoneId.of("Asia/Kolkata"))
                    .format(DateTimeFormatter.ofPattern("hh:mm a"));

                return "✅ *Success:* Naukri profile & `fullstack_resume.pdf` updated at *" + timeNow + " IST*!";
            }
        } catch (Throwable t) {
            t.printStackTrace();
            String rootCause = getRootCauseMessage(t);
            return "❌ *Error updating Naukri profile:*\n" + rootCause;
        } finally {
            try {
                if (tempAuthFile != null) Files.deleteIfExists(tempAuthFile);
                if (tempResumeFile != null) Files.deleteIfExists(tempResumeFile);
            } catch (Exception ignored) {}
        }
    }

    private String getRootCauseMessage(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        String fullTrace = sw.toString();
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String summary = root.getClass().getName() + ": " + root.getMessage();
        return summary + "\n```\n" + fullTrace.substring(0, Math.min(fullTrace.length(), 900)) + "\n```";
    }

    private Path resolveFullStackResume() throws Exception {
        Path tempFile = Files.createTempFile("Priyanshu_Sharma_FullStack_", ".pdf");

        // 1. Check /app/data/fullstack_resume.pdf (saved via Telegram upload)
        Path savedPath = Paths.get(SAVED_RESUME_PATH);
        if (Files.exists(savedPath) && Files.size(savedPath) > 0) {
            Files.copy(savedPath, tempFile, StandardCopyOption.REPLACE_EXISTING);
            return tempFile;
        }

        // 2. Check classpath:resumes/fullstack_resume.pdf & classpath:fullstack_resume.pdf
        String[] locations = {
            "classpath:resumes/fullstack_resume.pdf",
            "classpath:/resumes/fullstack_resume.pdf",
            "classpath:fullstack_resume.pdf",
            "classpath:/fullstack_resume.pdf"
        };
        for (String loc : locations) {
            Resource res = resourceLoader.getResource(loc);
            if (res.exists()) {
                try (InputStream in = res.getInputStream()) {
                    Files.copy(in, tempFile, StandardCopyOption.REPLACE_EXISTING);
                }
                return tempFile;
            }
        }

        // 3. Check ClassPathResource directly
        for (String path : List.of("resumes/fullstack_resume.pdf", "fullstack_resume.pdf")) {
            ClassPathResource cpr = new ClassPathResource(path);
            if (cpr.exists()) {
                try (InputStream in = cpr.getInputStream()) {
                    Files.copy(in, tempFile, StandardCopyOption.REPLACE_EXISTING);
                }
                return tempFile;
            }
        }

        // 4. Fallback: Base64 env variable on Render
        if (fullstackResumeBase64 != null && !fullstackResumeBase64.isBlank()) {
            byte[] pdfBytes = Base64.getDecoder().decode(fullstackResumeBase64.replaceAll("\s+", ""));
            Files.write(tempFile, pdfBytes);
            return tempFile;
        }

        Files.deleteIfExists(tempFile);
        return null;
    }

    private void humanDelay(int minMs, int maxMs) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextInt(minMs, maxMs + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
