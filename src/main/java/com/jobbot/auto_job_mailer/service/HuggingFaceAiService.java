package com.jobbot.auto_job_mailer.service;

import com.jobbot.auto_job_mailer.entity.EmailQueue;
import com.jobbot.auto_job_mailer.repository.EmailQueueRepository;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@SuppressWarnings("null")
@Service
public class HuggingFaceAiService {

    private static final String GITHUB_URL = "https://github.com";
    private static final String LINKEDIN_URL = "https://linkedin.com";
    private static final String PHONE = "+91-9870945257";
    private static final String HF_API_URL = "https://" + "router.huggingface.co" + "/v1/chat/completions";

    private static final String SYSTEM_PROMPT =
        "You are Priyanshu Sharma, an MCA 2026 Software Engineer writing tailored, high-converting cold application emails.\n" +
        "You will be given [RESUMES], [RAW_CONTEXT], and [TARGET_EMAILS].\n\n" +
        "CRITICAL RULES:\n" +
        "1. Generate ONE distinct JSON object for EACH email in [TARGET_EMAILS].\n" +
        "2. NEVER mention any company name anywhere in the subject or body. Always start the body strictly with \"Hi Hiring Team,\".\n" +
        "3. ROLE & RESUME MATCHING:\n" +
        "   - Carefully read the text around EACH specific email in [RAW_CONTEXT] to identify its exact role and required tech stack.\n" +
        "   - If the role is strictly Frontend / React.js / Next.js / UI -> set \"resumeType\": \"FRONTEND\".\n" +
        "   - If the role is Testing / QA / SDET / Automation -> set \"resumeType\": \"BACKEND\", keep the pitch backend-oriented, and explicitly mention that you are actively looking for Software Testing/QA as well as Java Backend Engineer roles.\n" +
        "   - For ALL other roles (Java, Spring Boot, Backend, Full-Stack, Software Engineer) -> set \"resumeType\": \"BACKEND\".\n" +
        "4. HUMAN-LIKE ANTI-AI RULES:\n" +
        "   - Write like a sharp, practical engineer—clear, polite, and direct.\n" +
        "   - BANNED WORDS: 'delve', 'thrilled', 'passionate', 'testament', 'tapestry', 'exciting', 'realm', 'leverage', 'spearheaded', 'dynamic', 'keen', 'foster'.\n" +
        "   - NEVER use \"I hope this email finds you well\" or \"quick 5-minute chat\".\n\n" +
        "EMAIL FORMAT:\n" +
        "1. Subject: \"Application for <Specific Role> – Priyanshu Sharma\"\n" +
        "2. Body (110-140 words max, plain text):\n" +
        "   - Greeting: \"Hi Hiring Team,\"\n" +
        "   - Opening: Directly align your hands-on experience with <Specific Role> (if Testing/QA, emphasize strong backend roots and openness to both Software Testing/QA and Java Backend roles).\n" +
        "   - Proof of Work (2-3 crisp bullets tailored to the role's tech stack from [RESUMES]):\n" +
        "     • Backend/Testing: Cyborg ERP internship, ASHAMESH (Spring Boot microservices, Kafka, Redis, 100 concurrent reqs validated via Postman), SCRYP (25+ REST APIs, JWT/RBAC, 40% faster MySQL queries, JUnit 5/Mockito).\n" +
        "     • Frontend: Cyborg ERP (live Next.js + Tailwind portal cyborgexam.com, SSR, SEO), Login Computer (Top 3 Google rank), WeatherFlight-Pro.\n" +
        "   - Value Line: Backed by strong core engineering fundamentals, I bring a disciplined, fast-learning mindset and am ready to contribute meaningfully from Day 1.\n" +
        "   - Closing: My updated resume is attached for your review. I am available to join immediately and look forward to the opportunity to contribute to your team.\n" +
        "   - Sign-off:\n" +
        "     Best regards,\n" +
        "     Priyanshu Sharma\n" +
        "     Phone: " + PHONE + "\n" +
        "     GitHub: " + GITHUB_URL + "\n" +
        "     LinkedIn: " + LINKEDIN_URL + "\n\n" +
        "OUTPUT RULE:\n" +
        "Return STRICTLY a valid JSON array. No markdown, no explanations:\n" +
        "[{\"email\": \"...\", \"resumeType\": \"BACKEND\", \"subject\": \"...\", \"body\": \"...\"}]";
    @Value("${huggingface.api.key}")
    private String hfApiKey;

    @Value("${huggingface.model.name:meta-llama/Llama-3.1-8B-Instruct}")
    private String hfModelName;

    private final PdfService pdfService;
    private final EmailQueueRepository queueRepository;
    private final RestClient restClient;

    public HuggingFaceAiService(PdfService pdfService, EmailQueueRepository queueRepository) {
        this.pdfService = pdfService;
        this.queueRepository = queueRepository;
        this.restClient = RestClient.create();
    }

    public int processJobTextAndQueueEmails(String jobTextContent) {
        if (jobTextContent == null || jobTextContent.isBlank()) return 0;

        List<String> validEmails = extractUniqueEmails(jobTextContent);
        if (validEmails.isEmpty()) return 0;

        String resumesContext =
            "[BACKEND_AND_TESTING_RESUME]:\n" + pdfService.extractResumeText("backend_resume.pdf") +
            "\n\n[FRONTEND_RESUME]:\n" + pdfService.extractResumeText("frontend_resume.pdf");

        int totalQueued = 0;
        int batchSize = 2;
        for (int i = 0; i < validEmails.size(); i += batchSize) {
            List<String> batch = validEmails.subList(i, Math.min(i + batchSize, validEmails.size()));
            totalQueued += processBatch(batch, jobTextContent, resumesContext);
        }
        return totalQueued;
    }
    private int processBatch(List<String> emailBatch, String fullContext, String resumesContext) {
        String trimmedContext = fullContext.length() > 6000 ? fullContext.substring(0, 6000) : fullContext;
        String userPrompt =
            "[TARGET_EMAILS_FOR_THIS_BATCH]:\n" + String.join(", ", emailBatch) +
            "\n\n[RESUMES]:\n" + resumesContext +
            "\n\n[RAW_CONTEXT]:\n" + trimmedContext;

        try {
            String rawResponse = callHuggingFaceWithFallbackModels(userPrompt);
            JSONArray extractedJobs = parseJsonArray(rawResponse);
            int queued = queueValidEmails(extractedJobs);

            for (String email : emailBatch) {
                if (!queueRepository.existsByRecipientEmail(email)) {
                    queued += queueSingleSmartFallback(email, fullContext);
                }
            }
            return queued;
        } catch (Exception e) {
            System.err.println("[HF AI Batch Fallback] Reason: " + e.getMessage());
            int fallbackCount = 0;
            for (String email : emailBatch) {
                fallbackCount += queueSingleSmartFallback(email, fullContext);
            }
            return fallbackCount;
        }
    }

    private String callHuggingFaceWithFallbackModels(String userPrompt) {
        List<String> modelsToTry = List.of(
            hfModelName.trim(),
            "meta-llama/Llama-3.1-8B-Instruct",
            "Qwen/Qwen2.5-72B-Instruct",
            "mistralai/Mistral-7B-Instruct-v0.3"
        );

        Exception lastException = null;
        for (String model : modelsToTry) {
            try {
                JSONObject payload = new JSONObject()
                    .put("model", model)
                    .put("max_tokens", 1800)
                    .put("temperature", 0.3)
                    .put("messages", new JSONArray()
                        .put(new JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
                        .put(new JSONObject().put("role", "user").put("content", userPrompt)));

                String response = restClient.post()
                    .uri(HF_API_URL)
                    .header("Authorization", "Bearer " + hfApiKey.trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload.toString())
                    .retrieve()
                    .body(String.class);

                System.out.println("[HF AI SUCCESS] Used model: " + model);
                return new JSONObject(response)
                    .getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content");
            } catch (Exception e) {
                lastException = e;
            }
        }
        throw new RuntimeException("All HF models failed", lastException);
    }

    private List<String> extractUniqueEmails(String text) {
        Set<String> emails = new LinkedHashSet<>();
        Matcher matcher = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}").matcher(text);
        while (matcher.find()) {
            String email = matcher.group().toLowerCase();
            if (!email.contains("noreply") && !email.contains("no-reply") && !queueRepository.existsByRecipientEmail(email)) {
                emails.add(email);
            }
        }
        return new ArrayList<>(emails);
    }

    private JSONArray parseJsonArray(String aiContent) {
        String cleaned = aiContent.replace("```json", "").replace("```", "").trim();
        int start = cleaned.indexOf('[');
        int end = cleaned.lastIndexOf(']');
        if (start == -1 || end == -1 || start >= end) return new JSONArray();
        return new JSONArray(cleaned.substring(start, end + 1));
    }
    private int queueValidEmails(JSONArray jobs) {
        int queuedCount = 0;
        for (int i = 0; i < jobs.length(); i++) {
            JSONObject item = jobs.getJSONObject(i);
            String email = item.optString("email", "").trim().toLowerCase();
            String resumeType = item.optString("resumeType", "BACKEND").trim();
            String subject = item.optString("subject", "").trim();
            String body = item.optString("body", "").trim();

            if (email.contains("@") && !subject.isEmpty() && !body.isEmpty() && !queueRepository.existsByRecipientEmail(email)) {
                EmailQueue queueItem = new EmailQueue();
                queueItem.setRecipientEmail(email);
                queueItem.setResumeFileName("FRONTEND".equalsIgnoreCase(resumeType) ? "frontend_resume.pdf" : "backend_resume.pdf");
                queueItem.setSubject(subject);
                queueItem.setBody(body);
                queueRepository.save(queueItem);
                queuedCount++;
            }
        }
        return queuedCount;
    }

    private int queueSingleSmartFallback(String email, String fullContext) {
        if (queueRepository.existsByRecipientEmail(email)) return 0;

        String lower = fullContext.toLowerCase();
        boolean isTesting = lower.contains("qa") || lower.contains("testing") || lower.contains("selenium") || lower.contains("sdet");
        boolean isFrontendOnly = (lower.contains("frontend") || lower.contains("react") || lower.contains("next.js"))
                && !lower.contains("java") && !lower.contains("spring") && !lower.contains("backend") && !isTesting;

        String chosenResume = isFrontendOnly ? "frontend_resume.pdf" : "backend_resume.pdf";
        String roleHeading = isTesting ? "Software Testing / Java Backend Engineer" : "Java Backend / Software Engineer";
        String openingLine = isTesting
                ? "I am applying for the Software Testing / Backend Engineering opportunity. With strong backend engineering roots in Java and Spring Boot, I am actively looking for Software Testing/QA as well as Java Backend Engineer roles where I can ensure reliability and build scalable systems."
                : "I am applying for the Software Engineer role. As a Software Engineer Intern at Cyborg ERP and MCA 2026 graduate, my hands-on experience aligns well with your engineering needs:";

        String subject = "Application for " + roleHeading + " – Priyanshu Sharma";
        String body =
            "Hi Hiring Team,\n\n" +
            openingLine + "\n\n" +
            "• Backend & Microservices: Built ASHAMESH (Spring Boot, Kafka, Redis, PostgreSQL, Docker) and SCRYP (25+ REST APIs with JWT/RBAC, 40% faster MySQL queries).\n" +
            "• Quality & API Validation: Experienced with automated unit/integration testing (JUnit 5, Mockito) and API load validation using Postman across 100+ concurrent requests.\n" +
            "• Positive Day-1 Impact: Backed by strong core engineering fundamentals, I bring a disciplined, fast-learning mindset and am ready to adapt to any tools your team uses.\n\n" +
            "My updated resume is attached for your review. I am available to join immediately and look forward to the opportunity to contribute to your team.\n\n" +
            "Best regards,\n" +
            "Priyanshu Sharma\n" +
            "Phone: " + PHONE + "\n" +
            "GitHub: " + GITHUB_URL + "\n" +
            "LinkedIn: " + LINKEDIN_URL;

        EmailQueue q = new EmailQueue();
        q.setRecipientEmail(email);
        q.setResumeFileName(chosenResume);
        q.setSubject(subject);
        q.setBody(body);
        queueRepository.save(q);
        return 1;
    }
}
