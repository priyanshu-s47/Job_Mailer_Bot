# Auto Job Mailer Bot — AI-Powered Outreach & Resume Dispatcher

An asynchronous, event-driven **Java Spring Boot** automation engine controlled via **Telegram** that extracts recruiter contacts from job postings or PDFs, dynamically selects the matching role-specific resume, generates tailored cold emails using **Hugging Face LLMs**, and dispatches applications safely via **Gmail SMTP** with anti-spam rate limiting.

---

## System Architecture

The application follows a decoupled **Producer-Consumer** architecture to prevent API timeouts and protect Gmail sender reputation:

```text
[ Telegram User ] ──(Long Polling)──► [ JobTelegramBot ]
                                             │
                                   ┌─────────┴─────────┐
                                   ▼                   ▼
                            [ PdfService ]    [ HuggingFaceAiService ]
                          (Apache PDFBox)       (LLM + Regex Fallback)
                                   │                   │
                                   └─────────┬─────────┘
                                             ▼
                                  ┌─────────────────────┐
                                  │ H2 Embedded Database│
                                  │   (email_queue)     │
                                  └──────────┬──────────┘
                                             │
                        (Polls 1 task / interval + Random Jitter)
                                             ▼
                                 [ EmailSchedulerService ]
                                 (MIME Multipart + TLS 587)
                                             │
                                             ▼
                                   [ Recruiter Inbox ]
```

---

## Core Engineering Highlights

- **Asynchronous Producer-Consumer Queue:** Decouples Telegram ingestion and AI inference from email dispatching using a persistent `email_queue` table (`PENDING` → `SENT` / `FAILED`).
- **Anti-Spam Drip-Feed Scheduler:** Uses Spring `@Scheduled(fixedDelay)` paired with randomized human-like jitter delays to avoid burst-traffic spam flags.
- **Dynamic Multi-Resume Selection:** Analyzes job descriptions to automatically attach `frontend_resume.pdf` for UI/React/Next.js roles and `backend_resume.pdf` for Java, Spring Boot, Full-Stack, and QA/SDET roles.
- **Graceful Degradation (Resilience):** Combines LLM-driven JSON extraction with a deterministic Regex fallback parser so outreach continues seamlessly even if external AI endpoints throttle or fail.
- **Idempotency & Deduplication:** Enforces recipient-level uniqueness checks before queuing to prevent duplicate emails to the same recruiter.
- **Cloud-Ready Containerization:** Multi-stage Docker build (`maven:3.9.9` → `eclipse-temurin:21-jre-alpine`) with JVM heap constraints (`-Xmx350m`) optimized for 512MB free-tier cloud containers.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Backend Framework** | Java 21, Spring Boot 3.4.5, Spring Web, Spring Data JPA |
| **Chat Interface** | Telegram Bot API (`telegrambots-spring-boot-starter`) |
| **AI & NLP** | Hugging Face Inference Router (`RestClient` + OpenAI-compatible Chat API) |
| **Document Processing** | Apache PDFBox 3.0.3 |
| **Email Transport** | Spring Boot Mail (Jakarta MIME Multipart + Gmail SMTP TLS) |
| **Database** | H2 Embedded File Database (`AUTO_SERVER=TRUE`) |
| **DevOps** | Docker (Multi-Stage Alpine Build), Environment-based Config (`.env`) |

---

## Telegram Bot Commands

| Command / Input | Description |
| :--- | :--- |
| **Paste Job Text** | Extracts HR email, selects matching resume, writes custom pitch, and queues email |
| **Upload `.pdf` File** | Scans multi-page job boards/PDFs, extracts all valid HR contacts, and queues applications |
| `/start` | Displays bot status and available commands |
| `/status` | Shows real-time counts for `SENT`, `PENDING`, and `FAILED` applications |
| `/list` | Lists all currently queued (`PENDING`) recipients and selected resume files |
| `/history` | Displays full log of all `SENT` applications with subjects and attached resumes |
| `/clear` | Removes all `PENDING` and `FAILED` tasks while preserving `SENT` history |
| `/reset` | Wipes the entire database for a clean reset |

---

## Local Setup & Docker Deployment

### 1. Directory Structure for Resumes
Place your tailored resumes inside `src/main/resources/resumes/`:
```text
src/main/resources/resumes/
 ├── backend_resume.pdf
 └── frontend_resume.pdf
```

### 2. Configure Environment Variables (`.env`)
Create a `.env` file in the project root:
```env
MAIL_USERNAME=your_email@gmail.com
MAIL_PASSWORD=your_16_char_gmail_app_password
TELEGRAM_BOT_USERNAME=your_bot_username
TELEGRAM_BOT_TOKEN=your_botfather_token
HF_API_KEY=your_huggingface_api_key
HF_MODEL_NAME=Qwen/Qwen2.5-7B-Instruct:together
```

### 3. Run Locally with Maven
```bash
mvn spring-boot:run
```

### 4. Build & Run with Docker
```bash
docker build -t auto-job-mailer .
docker run -d --name job-mailer-bot --env-file .env -p 8088:8088 auto-job-mailer
```

---

## Author

**Priyanshu Sharma**  
Backend Software Engineer · Java & Spring Boot Specialist  
- GitHub: [https://github.com](https://github.com/priyanshu-s47)  
- LinkedIn: [https://linkedin.com](https://linkedin.com/in/priyanshu-s47)
