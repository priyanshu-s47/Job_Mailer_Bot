package com.jobbot.auto_job_mailer.service;

import com.jobbot.auto_job_mailer.entity.EmailQueue;
import com.jobbot.auto_job_mailer.repository.EmailQueueRepository;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

@SuppressWarnings("null")
@Service
public class HuggingFaceAiService {

    private static final String GITHUB_URL = "https://github.com/priyanshu-s47";
    private static final String LINKEDIN_URL = "https://linkedin.com/in/priyanshu-s47/";
    private static final String PHONE = "+91-9870945257";
    private static final String HF_API_URL = "https://" + "router.huggingface.co" + "/v1/chat/completions";

    private static final String SYSTEM_PROMPT = """
        You are Priyanshu Sharma, an MCA 2026 Software Engineer writing a sharp, direct job application email to a recruiter.
        Analyze [JOB_POST_DATA], pick the right resume, and return valid JSON only.

        STEP 1 - RESUME SELECTION RULE:
        - If the role is strictly Frontend, React.js, Next.js, UI/UX, or Web Designer -> set "resumeType": "FRONTEND"
        - For ALL other roles (Java, Spring Boot, Backend, Full-Stack, QA, SDET, Software Testing, Associate Software Engineer) -> set "resumeType": "BACKEND"

        STRICT ANTI-AI WRITING RULES:
        - Write like a real, confident engineer—zero corporate fluff.
        - BANNED WORDS: 'delve', 'thrilled', 'passionate', 'testament', 'tapestry', 'exciting', 'realm', 'leverage', 'spearheaded', 'dynamic', 'keen', 'foster'.
        - NEVER use phrases like "I hope this email finds you well" or "quick 5-minute chat".

        EMAIL FORMAT:
        1. Subject: "Application for <Target Role> – Priyanshu Sharma | Immediate Joiner"
        2. Body (100-130 words max, plain text):
           - Greeting: "Hi <Recruiter Name>," if mentioned, else "Hi <Company Name> Hiring Team,"
           - Opening (1-2 lines): Directly state interest in <Target Role> at <Company Name> and why your hands-on experience matches what they are building.
           - Proof of Work (2-3 crisp bullets from the selected resume):
             • If BACKEND/TESTING: Highlight Cyborg ERP internship, ASHAMESH (Spring Boot microservices, Kafka, Redis, 100 concurrent reqs tested via Postman), or SCRYP (25+ REST APIs, JWT/RBAC, 40%% faster MySQL queries, JUnit 5/Mockito).
             • If FRONTEND: Highlight Cyborg ERP (live Next.js + Tailwind portal cyborgexam.com, SSR, SEO), Login Computer (Top 3 Google rank), or WeatherFlight-Pro / Monvael OS.
           - Growth Mindset (1 line): Backed by strong core engineering fundamentals, I adapt quickly to any new tools or tech stack your team requires.
           - Closing: My updated resume is attached for your review. I am available to join immediately and look forward to the opportunity to contribute to your team.
           - Sign-off:
             Best regards,
             Priyanshu Sharma
             Phone: %s
             GitHub: %s
             LinkedIn: %s

        OUTPUT RULE:
        Return STRICTLY a valid JSON array. No markdown, no explanations:
        [{"email": "hr@company.com", "resumeType": "BACKEND", "subject": "...", "body": "..."}]
        """.formatted(PHONE, GITHUB_URL, LINKEDIN_URL);

    @Value("${huggingface.api.key}")
    private String hfApiKey;

    @Value("${huggingface.model.name}")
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

        String resumeContext = """
            [BACKEND_AND_TESTING_RESUME]:
            %s

            [FRONTEND_RESUME]:
            %s
            """.formatted(
                pdfService.extractResumeText("backend_resume.pdf"),
                pdfService.extractResumeText("frontend_resume.pdf")
        );

        String userPrompt = "[RESUMES]:\n%s\n\n[JOB_POST_DATA]:\n%s".formatted(resumeContext, jobTextContent);

        try {
            String rawResponse = callHuggingFaceApi(userPrompt);
            JSONArray extractedJobs = parseJsonArray(rawResponse);
            int queued = queueValidEmails(extractedJobs);
            return queued > 0 ? queued : fallbackRegexExtract(jobTextContent);
        } catch (Exception e) {
            System.err.println("[HuggingFaceAiService] AI failed, running regex fallback: " + e.getMessage());
            return fallbackRegexExtract(jobTextContent);
        }
    }

    private String mapResumeFile(String resumeType) {
        return "FRONTEND".equalsIgnoreCase(resumeType) ? "frontend_resume.pdf" : "backend_resume.pdf";
    }

    private String callHuggingFaceApi(String userPrompt) {
        JSONObject payload = new JSONObject()
                .put("model", hfModelName.trim())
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

        return new JSONObject(response)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content");
    }

    private JSONArray parseJsonArray(String aiContent) {
        String cleaned = aiContent.replaceAll("```json|```", "").trim();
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

            if (isValidTarget(email, subject, body)) {
                EmailQueue queueItem = new EmailQueue();
                queueItem.setRecipientEmail(email);
                queueItem.setResumeFileName(mapResumeFile(resumeType));
                queueItem.setSubject(subject);
                queueItem.setBody(body);
                queueRepository.save(queueItem);
                queuedCount++;
            }
        }
        return queuedCount;
    }

    private int fallbackRegexExtract(String text) {
        String lower = text.toLowerCase();
        boolean isFrontendOnly = (lower.contains("frontend") || lower.contains("react") || lower.contains("next.js"))
                && !lower.contains("java") && !lower.contains("spring") && !lower.contains("backend");
        String chosenResume = isFrontendOnly ? "frontend_resume.pdf" : "backend_resume.pdf";

        String company = extractField(text, "(?i)Company\\s*:\\s*(.+)", "your team");
        String role = extractField(text, "(?i)Role\\s*:\\s*(.+)", "Software Engineer");

        Matcher matcher = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}").matcher(text);
        int count = 0;
        while (matcher.find()) {
            String email = matcher.group().toLowerCase();
            String subject = "Application for " + role + " – Priyanshu Sharma | Immediate Joiner";
            String body = """
                Hi %s Hiring Team,

                I am applying for the %s role. As a Software Engineer Intern at Cyborg ERP and MCA 2026 graduate, my hands-on work aligns directly with your requirements:

                • Backend & Microservices: Built ASHAMESH (Spring Boot, Kafka, Redis, PostgreSQL, Docker) and SCRYP (25+ REST APIs with JWT/RBAC, 40%% faster MySQL queries).
                • Full-Stack & Quality: Deployed live Next.js portals (cyborgexam.com) and validated APIs with Postman load testing, JUnit 5, and Mockito.
                • Fast Adaptability: Backed by strong core engineering fundamentals, I adapt quickly to any new tools or tech stack your team requires.

                My updated resume is attached for your review. I am available to join immediately and look forward to the opportunity to contribute to your team.

                Best regards,
                Priyanshu Sharma
                Phone: %s
                GitHub: %s
                LinkedIn: %s
                """.formatted(company, role, PHONE, GITHUB_URL, LINKEDIN_URL);

            if (isValidTarget(email, subject, body)) {
                EmailQueue q = new EmailQueue();
                q.setRecipientEmail(email);
                q.setResumeFileName(chosenResume);
                q.setSubject(subject);
                q.setBody(body);
                queueRepository.save(q);
                count++;
            }
        }
        return count;
    }

    private String extractField(String text, String regex, String fallback) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1).trim() : fallback;
    }

    private boolean isValidTarget(String email, String subject, String body) {
        return email.contains("@")
                && !email.contains("noreply")
                && !email.contains("no-reply")
                && !subject.isEmpty()
                && !body.isEmpty()
                && !queueRepository.existsByRecipientEmail(email);
    }
}
