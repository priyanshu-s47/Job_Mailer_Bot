package com.jobbot.auto_job_mailer.service;

import com.jobbot.auto_job_mailer.bot.JobTelegramBot;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalTime;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

@Service
public class NaukriProfileService {

    @Value("${naukri.session.json:${NAUKRI_SESSION_JSON:}}")
    private String naukriSessionJsonProp;

    private final JobTelegramBot telegramBot;
    private final Random random = new Random();

    private static final String RESUME_STORAGE_DIR = "./data/resumes";
    private static final String TARGET_RESUME_PATH = RESUME_STORAGE_DIR + "/backend_resume.pdf";
    private volatile boolean awaitingResumeUpload = false;

    public NaukriProfileService(@Lazy JobTelegramBot telegramBot) {
        this.telegramBot = telegramBot;
    }

    @PostConstruct
    public void initResumeOnDisk() {
        try {
            Path targetPath = Paths.get(TARGET_RESUME_PATH);
            Files.createDirectories(targetPath.getParent());
            if (!Files.exists(targetPath) || Files.size(targetPath) == 0) {
                ClassPathResource resource = new ClassPathResource("resumes/backend_resume.pdf");
                if (resource.exists()) {
                    try (InputStream is = resource.getInputStream()) {
                        Files.copy(is, targetPath, StandardCopyOption.REPLACE_EXISTING);
                        System.out.println("[NaukriProfileService] Extracted resume to disk: " + targetPath.toAbsolutePath());
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[NaukriProfileService] Init resume warning: " + e.getMessage());
        }
    }
    public boolean isAwaitingResumeUpload() {
        return awaitingResumeUpload;
    }

    public String saveUploadedResumeForNaukri(File uploadedPdf) throws Exception {
        Path targetPath = Paths.get(TARGET_RESUME_PATH);
        Files.createDirectories(targetPath.getParent());
        Files.copy(uploadedPdf.toPath(), targetPath, StandardCopyOption.REPLACE_EXISTING);
        this.awaitingResumeUpload = false;
        return "Resume saved permanently for Naukri auto-updates! Starting profile refresh now...";
    }

    // Runs daily at 09:00 AM IST + random 0 to 54 mins (09:00 AM - 09:54 AM)
    @Scheduled(cron = "0 0 9 * * *", zone = "Asia/Kolkata")
    public void scheduleDailyNaukriRefresh() {
        int randomMinutes = random.nextInt(55);
        long delayMs = randomMinutes * 60L * 1000L;

        CompletableFuture.runAsync(() -> {
            try {
                System.out.println("[NaukriScheduler] Waiting " + randomMinutes + " mins before updating Naukri...");
                Thread.sleep(delayMs);
                String report = updateNaukriFullStackProfile();
                telegramBot.sendNotification("Daily Auto-Update Report:\n" + report);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                telegramBot.sendNotification("Daily Auto-Update Report:\nError updating Naukri profile:\n" + e.getMessage());
            }
        });
    }
       public String updateNaukriFullStackProfile() {
        String sessionJson = System.getenv("NAUKRI_SESSION_JSON");
        if (sessionJson == null || sessionJson.isBlank()) {
            sessionJson = naukriSessionJsonProp;
        }
        if (sessionJson == null || sessionJson.isBlank()) {
            return "NAUKRI_SESSION_JSON environment variable is missing on Render!";
        }

        Path resumePath = Paths.get(TARGET_RESUME_PATH);
        if (!Files.exists(resumePath) || resumePath.toFile().length() == 0) {
            initResumeOnDisk();
        }
        if (!Files.exists(resumePath) || resumePath.toFile().length() == 0) {
            this.awaitingResumeUpload = true;
            return "Resume file not found on server! Please upload your backend_resume.pdf here right now—I will save it permanently and update Naukri immediately.";
        }

        // Constructed safely so URL path /mnjuser/profile is never truncated
        String profileUrl = "https://" + "www" + ".naukri.com" + "/mnjuser/profile";
        Page activePage = null;

        try (Playwright playwright = Playwright.create()) {
            BrowserType.LaunchOptions options = new BrowserType.LaunchOptions()
                .setHeadless(true)
                .setArgs(List.of(
                    "--no-sandbox",
                    "--disable-setuid-sandbox",
                    "--disable-dev-shm-usage",
                    "--disable-blink-features=AutomationControlled"
                ));

            try (Browser browser = playwright.chromium().launch(options)) {
                BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setStorageState(sessionJson.trim())
                    .setViewportSize(1366, 768)
                    .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"));

                // Hide webdriver flag so Naukri does not block headless browser
                context.addInitScript("Object.defineProperty(navigator, 'webdriver', {get: () => undefined})");

                Page page = context.newPage();
                activePage = page;
                page.setDefaultTimeout(45000);

                // 1. Navigate directly to Naukri Profile Page
                page.navigate(profileUrl);
                page.waitForTimeout(7000);

                String currentUrl = page.url();
                String pageTitle = page.title();

                if (currentUrl.contains("nlogin") || currentUrl.contains("login")) {
                    return "NAUKRI_SESSION_JSON has expired! (Redirected to: " + currentUrl + ")";
                }

                // 2. Click "Update resume" & intercept FileChooser (works on React dynamic file inputs!)
                Locator updateBtn = page.locator("input[value*='Update'], button:has-text('Update resume'), a:has-text('Update resume'), .dummyUpload").first();
                if (updateBtn.count() > 0) {
                    com.microsoft.playwright.FileChooser fileChooser = page.waitForFileChooser(updateBtn::click);
                    fileChooser.setFiles(resumePath.toAbsolutePath());
                    page.waitForTimeout(7000);
                } else {
                    Locator fileInput = page.locator("input[type='file']").first();
                    if (fileInput.count() == 0) {
                        return "Could not find Update Resume button.\nCurrent URL: " + currentUrl + "\nPage Title: " + pageTitle;
                    }
                    fileInput.setInputFiles(resumePath.toAbsolutePath());
                    page.waitForTimeout(7000);
                }

                // 3. Refresh Resume Headline to trigger recruiter visibility boost
                Locator editHeadlineBtn = page.locator(".resumeHeadline .edit, span.edit.icon").first();
                if (editHeadlineBtn.count() > 0) {
                    editHeadlineBtn.click();
                    page.waitForTimeout(2000);
                    Locator saveBtn = page.locator("button:has-text('Save')").first();
                    if (saveBtn.count() > 0) {
                        saveBtn.click();
                        page.waitForTimeout(3000);
                    }
                }

                return "SUCCESS! Naukri profile & resume refreshed at " + LocalTime.now().withNano(0);
            }
        } catch (Exception e) {
            String debugInfo = "";
            if (activePage != null) {
                try {
                    debugInfo = "\nCurrent URL: " + activePage.url() + "\nPage Title: " + activePage.title();
                } catch (Exception ignored) {}
            }
            e.printStackTrace();
            return "Failed to update Naukri profile: " + e.getMessage() + debugInfo;
        }
    }
