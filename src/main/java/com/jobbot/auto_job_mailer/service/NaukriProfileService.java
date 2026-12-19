
package com.jobbot.auto_job_mailer.service;

import com.jobbot.auto_job_mailer.bot.JobTelegramBot;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.LoadState;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ResourceLoader;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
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

    private static final String SAVED_RESUME_PATH =
            "/app/data/fullstack_resume.pdf";

    private static final String FULLSTACK_HEADLINE =
            "MCA 2026 | Full-Stack Software Engineer | Java, Spring Boot, Microservices, React.js, Next.js, REST APIs, MySQL, PostgreSQL, Docker | Immediate Joiner";


    // ==========================================
    // DAILY SCHEDULER
    // ==========================================

    @Scheduled(cron = "0 0 9 * * *", zone = "Asia/Kolkata")
    public void scheduleDailyNaukriRefresh() {

        int randomMinutes =
                ThreadLocalRandom.current().nextInt(1, 55);

        long randomDelayMs = randomMinutes * 60_000L;

        System.out.println(
                "[Naukri Scheduler] Triggered at 9 AM IST. "
                + "Waiting " + randomMinutes + " minutes."
        );

        CompletableFuture.runAsync(() -> {

            try {

                Thread.sleep(randomDelayMs);

                String status = updateNaukriFullStackProfile();

                telegramBot.sendNotification(
                        "⏰ *Daily Auto-Update Report:*\n" + status
                );

            } catch (InterruptedException e) {

                Thread.currentThread().interrupt();

                System.err.println(
                        "[Naukri Scheduler] Interrupted: "
                        + e.getMessage()
                );

            } catch (Exception e) {

                e.printStackTrace();

            }
        });
    }


    // ==========================================
    // SAVE TELEGRAM UPLOADED RESUME
    // ==========================================

    public String saveUploadedFullStackResume(InputStream pdfStream) {

        try {

            Path targetPath = Paths.get(SAVED_RESUME_PATH);

            if (targetPath.getParent() != null) {
                Files.createDirectories(targetPath.getParent());
            }

            Path tempFile = Files.createTempFile(
                    "naukri-upload-", ".pdf"
            );

            try {

                Files.copy(
                        pdfStream,
                        tempFile,
                        StandardCopyOption.REPLACE_EXISTING
                );

                validatePdf(tempFile);

                Files.copy(
                        tempFile,
                        targetPath,
                        StandardCopyOption.REPLACE_EXISTING
                );

            } finally {

                Files.deleteIfExists(tempFile);
            }

            return "✅ Saved `fullstack_resume.pdf` securely! "
                    + "Now run /naukri to update your profile.";

        } catch (Exception e) {

            e.printStackTrace();

            return "❌ Failed to save resume: " + e.getMessage();
        }
    }


    // ==========================================
    // MAIN NAUKRI PROFILE UPDATE
    // ==========================================

    public String updateNaukriFullStackProfile() {

        if (naukriSessionJson == null
                || naukriSessionJson.isBlank()) {

            return "❌ *Error:* NAUKRI_SESSION_JSON "
                    + "environment variable is missing!";
        }

        Path tempAuthFile = null;
        Path tempResumeFile = null;

        try {

            // Create temporary authentication file

            tempAuthFile = Files.createTempFile(
                    "naukri-auth-", ".json"
            );

            Files.writeString(
                    tempAuthFile,
                    naukriSessionJson,
                    StandardCharsets.UTF_8
            );

            // Resolve resume from available locations

            tempResumeFile = resolveFullStackResume();

            if (tempResumeFile == null) {

                return "❌ *Error:* Resume not found! "
                        + "Please upload fullstack_resume.pdf "
                        + "through Telegram.";
            }


            // ==================================
            // PLAYWRIGHT INITIALIZATION
            // ==================================

            System.out.println(
                    "[Naukri] Initializing Playwright..."
            );

            try (
                    Playwright playwright = Playwright.create();

                    Browser browser = playwright.chromium().launch(
                            new BrowserType.LaunchOptions()
                                    .setHeadless(true)
                                    .setArgs(List.of(
                                            "--no-sandbox",
                                            "--disable-dev-shm-usage",
                                            "--disable-gpu"
                                    ))
                    );

                    BrowserContext context = browser.newContext(
                            new Browser.NewContextOptions()
                                    .setStorageStatePath(tempAuthFile)
                                    .setUserAgent(
                                            "Mozilla/5.0 (Windows NT 10.0; "
                                            + "Win64; x64) AppleWebKit/537.36 "
                                            + "(KHTML, like Gecko) "
                                            + "Chrome/131.0.0.0 Safari/537.36"
                                    )
                    )
            ) {

                System.out.println(
                        "[Naukri] Browser initialized successfully."
                );

                Page page = context.newPage();

                // Open Naukri profile

                page.navigate(
                        "https://www.naukri.com/mnjuser/profile"
                );

                page.waitForLoadState(
                        LoadState.DOMCONTENTLOADED
                );

                humanDelay(3000, 5000);


                // Check session

                if (page.url().contains("nlogin/login")) {

                    return "⚠️ *Alert:* Naukri session expired! "
                            + "Regenerate naukri-auth.json and update "
                            + "NAUKRI_SESSION_JSON.";
                }


                // ==================================
                // UPLOAD RESUME
                // ==================================

                System.out.println(
                        "[Naukri] Uploading Full Stack Resume..."
                );

                Locator fileInput = page.locator(
                        "input[type='file']#attachCV, "
                        + "input[type='file']"
                ).first();

                fileInput.setInputFiles(tempResumeFile);

                humanDelay(4000, 6000);


                // ==================================
                // UPDATE RESUME HEADLINE
                // ==================================

                System.out.println(
                        "[Naukri] Updating resume headline..."
                );

                Locator editHeadlineBtn = page.locator(
                        "#lazyResumeHead .edit, "
                        + ".resumeHeadline .edit"
                ).first();

                if (editHeadlineBtn.isVisible()) {

                    editHeadlineBtn.click();

                    humanDelay(1500, 2500);

                    Locator headlineTextarea = page.locator(
                            "#resumeHeadlineTxt, "
                            + "textarea[id*='Headline']"
                    ).first();

                    headlineTextarea.fill("");

                    humanDelay(500, 1000);

                    headlineTextarea.fill(FULLSTACK_HEADLINE);

                    humanDelay(1000, 2000);

                    page.locator(
                            "button:has-text('Save')"
                    ).first().click();

                    humanDelay(2500, 4000);

                    System.out.println(
                            "[Naukri] Headline updated."
                    );

                } else {

                    System.out.println(
                            "[Naukri] Headline edit button not found. "
                            + "Resume upload was attempted."
                    );
                }


                // ==================================
                // SUCCESS RESPONSE
                // ==================================

                String timeNow = LocalTime.now(
                        ZoneId.of("Asia/Kolkata")
                ).format(
                        DateTimeFormatter.ofPattern("hh:mm a")
                );

                return "✅ *Success:* Naukri profile & "
                        + "`fullstack_resume.pdf` updated at *"
                        + timeNow + " IST*!";

            }

        } catch (Throwable t) {

            t.printStackTrace();

            String rootCause = getRootCauseMessage(t);

            return "❌ *Error updating Naukri profile:*\n"
                    + rootCause;

        } finally {

            // Cleanup temporary files

            try {

                if (tempAuthFile != null) {
                    Files.deleteIfExists(tempAuthFile);
                }

                if (tempResumeFile != null) {
                    Files.deleteIfExists(tempResumeFile);
                }

            } catch (Exception e) {

                System.err.println(
                        "[Naukri] Temporary file cleanup failed: "
                        + e.getMessage()
                );
            }
        }
    }


    // ==========================================
    // RESUME RESOLUTION
    // ==========================================

    private Path resolveFullStackResume() throws Exception {

        Path tempFile = Files.createTempFile(
                "Priyanshu_Sharma_FullStack-", ".pdf"
        );

        try {

            // 1. Check Telegram uploaded resume

            Path savedPath = Paths.get(SAVED_RESUME_PATH);

            if (Files.isRegularFile(savedPath)
                    && Files.size(savedPath) > 0) {

                Files.copy(
                        savedPath,
                        tempFile,
                        StandardCopyOption.REPLACE_EXISTING
                );

                validatePdf(tempFile);

                System.out.println(
                        "[Naukri] Resume loaded from saved path: "
                        + savedPath
                );

                return tempFile;
            }


            // 2. Check Spring Boot classpath resources

            String[] resourcePaths = {
                    "resumes/fullstack_resume.pdf",
                    "fullstack_resume.pdf"
            };

            ClassLoader classLoader =
                    Thread.currentThread().getContextClassLoader();

            for (String resourcePath : resourcePaths) {

                try (
                        InputStream input =
                                classLoader.getResourceAsStream(
                                        resourcePath
                                )
                ) {

                    if (input != null) {

                        Files.copy(
                                input,
                                tempFile,
                                StandardCopyOption.REPLACE_EXISTING
                        );

                        validatePdf(tempFile);

                        System.out.println(
                                "[Naukri] Resume loaded from classpath: "
                                + resourcePath
                        );

                        return tempFile;
                    }
                }
            }


            // 3. Check Spring ResourceLoader

            String[] locations = {
                    "classpath:resumes/fullstack_resume.pdf",
                    "classpath:/resumes/fullstack_resume.pdf",
                    "classpath:fullstack_resume.pdf",
                    "classpath:/fullstack_resume.pdf"
            };

            for (String location : locations) {

                org.springframework.core.io.Resource resource =
                        resourceLoader.getResource(location);

                if (resource.exists()) {

                    try (InputStream input =
                                 resource.getInputStream()) {

                        Files.copy(
                                input,
                                tempFile,
                                StandardCopyOption.REPLACE_EXISTING
                        );
                    }

                    validatePdf(tempFile);

                    System.out.println(
                            "[Naukri] Resume loaded from resource: "
                            + location
                    );

                    return tempFile;
                }
            }


            // 4. Base64 environment variable fallback

            if (fullstackResumeBase64 != null
                    && !fullstackResumeBase64.isBlank()) {

                String cleanBase64 =
                        fullstackResumeBase64.replaceAll("\\s+", "");

                byte[] pdfBytes =
                        Base64.getDecoder().decode(cleanBase64);

                Files.write(tempFile, pdfBytes);

                validatePdf(tempFile);

                System.out.println(
                        "[Naukri] Resume loaded from Base64 variable."
                );

                return tempFile;
            }


            // Resume not found

            throw new IllegalStateException(
                    "Resume not found. Checked: "
                    + SAVED_RESUME_PATH
                    + ", classpath:resumes/fullstack_resume.pdf"
                    + ", classpath:fullstack_resume.pdf"
                    + " and FULLSTACK_RESUME_BASE64."
            );

        } catch (Exception e) {

            Files.deleteIfExists(tempFile);

            throw e;
        }
    }


    // ==========================================
    // PDF VALIDATION
    // ==========================================

    private void validatePdf(Path file) throws Exception {

        if (!Files.isRegularFile(file)
                || Files.size(file) < 5) {

            throw new IllegalStateException(
                    "Resume file is empty or invalid."
            );
        }

        byte[] header = new byte[5];

        try (InputStream input = Files.newInputStream(file)) {

            if (input.read(header) != 5) {

                throw new IllegalStateException(
                        "Unable to read PDF header."
                );
            }
        }

        String signature = new String(
                header,
                StandardCharsets.US_ASCII
        );

        if (!signature.equals("%PDF-")) {

            throw new IllegalStateException(
                    "Invalid resume format. Expected PDF."
            );
        }
    }


    // ==========================================
    // ROOT CAUSE ERROR HANDLER
    // ==========================================

    private String getRootCauseMessage(Throwable t) {

        StringWriter sw = new StringWriter();

        t.printStackTrace(new PrintWriter(sw));

        String fullTrace = sw.toString();

        Throwable root = t;

        while (root.getCause() != null
                && root.getCause() != root) {

            root = root.getCause();
        }

        String summary =
                root.getClass().getName()
                + ": "
                + root.getMessage();

        return summary
                + "\n```\n"
                + fullTrace.substring(
                        0,
                        Math.min(fullTrace.length(), 1500)
                )
                + "\n```";
    }


    // ==========================================
    // HUMAN-LIKE DELAY
    // ==========================================

    private void humanDelay(int minMs, int maxMs) {

        try {

            Thread.sleep(
                    ThreadLocalRandom.current().nextInt(
                            minMs,
                            maxMs + 1
                    )
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();
        }
    }
}
