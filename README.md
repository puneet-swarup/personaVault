# PersonaVault

<img src="src/main/resources/static/icon-512.png" alt="PersonaVault" width="96" height="96"/>

**Local-first, single-user personal document assistant.**

Ask questions about your insurance policies, financial records, and medical history in plain English — get grounded, cited answers. Proactive alerts for renewals and deadlines.

> **100% offline. Nothing leaves your machine.**

[![CI](https://github.com/puneet-swarup/personaVault/actions/workflows/ci.yml/badge.svg)](https://github.com/puneet-swarup/personaVault/actions/workflows/ci.yml)
[![Latest Release](https://img.shields.io/github/v/release/puneet-swarup/personaVault?include_prereleases)](https://github.com/puneet-swarup/personaVault/releases)
[![Java](https://img.shields.io/badge/Java-21-blue.svg)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.4-green.svg)](https://spring.io/projects/spring-boot)
[![Spring AI](https://img.shields.io/badge/Spring_AI-1.0-purple.svg)](https://spring.io/projects/spring-ai)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16%20%7C%20pgvector-blue.svg)](https://www.postgresql.org/)
[![Ollama](https://img.shields.io/badge/Ollama-llama3--8b%20%7C%20qwen2.5--14b-black.svg)](https://ollama.com/)

---

## Why This Exists

I needed a way to query my own documents without sending sensitive data (insurance policies, medical reports, bank statements) to a cloud AI service. PersonaVault runs entirely on local hardware using a local LLM (via Ollama) and a local vector database (PostgreSQL + PGVector).

## Architecture at a Glance
```
Browser (Thymeleaf + vanilla JS + SSE)
│
▼
Spring Boot 3.4
├── ChatController → AnswerService (ADR-023 router)
│                      ├── wiki page found → answer from ./data/wiki/ page (Tier 3)
│                      └── no page        → QuestionAnswerAdvisor → PGVector (Tier 1)
│                    → Ollama
├── IngestionController → Tika → TokenTextSplitter → VectorStore
├── RenewalCheckerService (@Scheduled, daily 8 AM)
├── DocumentController
├── DashboardController
└── NotificationController
│
├── PostgreSQL + PGVector (vectors + relational)
├── ./data/documents/ (original files)
└── Ollama (localhost:11434)
```


## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 21 (LTS) |
| Framework | Spring Boot 3.4 |
| AI | Spring AI 1.0 + Ollama (Llama3-8B / Qwen2.5-14B) |
| Embeddings | nomic-embed-text (768-dim) |
| Vector + Relational DB | PostgreSQL 16 + PGVector |
| Document Parsing | Apache Tika + Tesseract OCR |
| Frontend | Thymeleaf + vanilla JS + SSE |
| Storage | Local filesystem |
| Security | Spring Security + AES-256-GCM field-level encryption |
| Build | Maven |

## Prerequisites

| Tool | Version | Install |
|---|---|---|
| Java | 21+ | https://adoptium.net |
| Maven | 3.9+ | https://maven.apache.org/download.cgi |
| Docker + Compose | 24+ | https://docs.docker.com/get-docker/ |
| Ollama | latest | https://ollama.com/download |

## Quick Start

```bash
# 1. Clone
git clone https://github.com/puneet-swarup/personaVault.git
cd personaVault

# 2. Configure environment
cp .env.example .env
# Edit .env — set DB_PASSWORD at minimum

# 3. Pull LLM models (one-time, ~5 GB)
ollama pull llama3:8b
ollama pull nomic-embed-text

# 4. Start database
docker compose up -d

# 5. Run
./mvnw spring-boot:run   

Open http://localhost:8080
```

### Git Hooks (Quality Gates)

This repo uses versioned git hooks to prevent bad code from entering the history.

After cloning, run once:

```bash
git config core.hooksPath scripts/hooks   
```

The app icon lives in `src/main/resources/static/icon.svg` (a person at the centre of a
vault door). `scripts/generate-icons.py` derives `favicon.ico` and the PNG set from it —
run it after editing the SVG (`pip install cairosvg pillow`).

## Knowledge Vault & Wiki

PersonaVault is not a search box over your documents. It keeps three tiers of truth
(ADR-015, ADR-016):

| Tier | What it holds | Where |
|---|---|---|
| 1 | Sources — the uploaded files and their chunks | `./data/documents/` + PGVector |
| 2 | Facts — typed, provenance-tracked values extracted at ingest | `entity` + `fact` tables |
| 3 | Synthesis — interlinked wiki pages compiled from facts | `./data/wiki/` |

Uploading a document extracts facts, then recompiles the wiki pages those facts touch.
The result is a plain-markdown vault you can open in Obsidian:

```
data/wiki/
  index.md                       ← generated table of contents
  entity/
    policy-hp-2025-00123.md      ← one page per policy, insurer, provider, ...
```

Every claim on a page carries a footnote back to the fact and the document it came from,
and the compiler refuses to write a page whose claims are uncited:

```markdown
| Expiry date | 2026-03-14 [^f:2] | 95% |

[^f:2]: from policy_hdfc.pdf, page 2
```

Chat walks three tiers and the reply carries a chip saying which one answered:

| Question | Tier | Work |
|---|---|---|
| "When does my policy expire?" | Fact | stored value rendered directly — **no model call** |
| "How has my coverage changed?" | Wiki | compiled page handed to the model as its only context |
| "What are the exclusions in clause 4?" | Search | vector search over the documents |

Every answer is footnoted to the fact and document it came from. When two documents
disagree about an exact value, the disagreement is queued for review and both values are
shown hedged rather than one silently winning (ADR-020).

Open `./data/wiki/` as a vault in [Obsidian](https://obsidian.md) for graph view,
backlinks and search. The files are canonical: edit them by hand and the next nightly
recompile (02:30) rewrites them from facts — so treat hand edits as comments to yourself,
not as state.

| Setting | Default | Meaning |
|---|---|---|
| `personavault.wiki.path` | `./data/wiki` | where markdown pages are written |
| `personavault.wiki.recompile-cron` | `0 30 2 * * *` | nightly full recompile |

## Configuration

All configuration via environment variables (see .env.example):

| Variable | Default | Description |
|---|---|---|
|DB_USER | personavault | Postgres username |
|DB_PASSWORD | personavault | Postgres password |
|OLLAMA_CHAT_MODEL | llama3:8b | Ollama chat model name |

## Session Log

Every conversation that changes this repository is recorded in
[`docs/sessions/`](docs/sessions/README.md): the prompts, the replies, the decisions and why
they were made, and what was left open. Read
[`docs/sessions/index.md`](docs/sessions/index.md) for the list; read a session file to see
how a decision in `docs/adr/` was reached.

## Design Decisions
All major architectural decisions are documented as ADR (Architecture Decision Records). Each ADR captures the context, decision, consequences, and rejected alternatives.

| # | Decision |
|---|---|
| [001](docs/adr/001-local-llm-over-cloud.md) | Local LLM (Ollama) over cloud API |
| [002](docs/adr/002-pgvector-over-chroma-qdrant.md) | PostgreSQL + PGVector over Chroma/Qdrant |
| [003](docs/adr/003-thymeleaf-vanilla-js-over-react-htmx.md) | Thymeleaf + vanilla JS + SSE over React/HTMX |
| [004](docs/adr/004-local-filesystem-over-minio.md) | Local filesystem over MinIO |
| [005](docs/adr/005-spring-ai-over-langchain4j.md) | Spring AI over LangChain4j |
| [006](docs/adr/006-scheduled-over-dbscheduler-v1.md) | @Scheduled over db-scheduler (v1) |
| [007](docs/adr/007-structured-extraction-over-pure-rag.md) | Structured extraction over pure RAG for exact facts |
| [008](docs/adr/008-aes-256-gcm-field-encryption.md) | AES-256-GCM field-level encryption |
| [009](docs/adr/009-in-memory-user-form-login.md) | In-memory user with form login |
| [010](docs/adr/010-bcrypt-password-encoding.md) | Bcrypt password encoding |
| [011](docs/adr/011-async-extraction.md) | Async extraction over synchronous |
| [012](docs/adr/012-configurable-alert-thresholds.md) | Configurable alert thresholds (DB + cache) |
| [013](docs/adr/013-document-deletion-cascade.md) | Document deletion cascade |
| [014](docs/adr/014-notification-channel-abstraction.md) | Notification channel abstraction (strategy pattern) |
| [015][adr015] | Persistent knowledge vault over pure RAG |
| [016][adr016] | Three-tier truth model & query escalation ladder |
| [017][adr017] | Generic typed entity + fact model (Policy as a view) |
| [018][adr018] | Schema-driven extraction registry |
| [019][adr019] | Temporal fact validity & versioning |
| [020][adr020] | Contradiction detection & review queue |
| [021][adr021] | Confidence scoring & provenance requirements |
| [022][adr022] | Wiki as markdown-on-disk (Obsidian-compatible) |
| [023][adr023] | Answer intent routing (tier escalation) |
| [024][adr024] | Corrections as first-class + feedback into extraction |
| [025][adr025] | Truth & accuracy telemetry |
| [026][adr026] | Extended deletion cascade & fact invalidation |
| [027][adr027] | Domain expansion policy |

[adr015]: docs/adr/015-persistent-knowledge-vault-over-pure-rag.md
[adr016]: docs/adr/016-three-tier-truth-model-and-query-escalation.md
[adr017]: docs/adr/017-generic-typed-entity-fact-model.md
[adr018]: docs/adr/018-schema-driven-extraction-registry.md
[adr019]: docs/adr/019-temporal-fact-validity-and-versioning.md
[adr020]: docs/adr/020-contradiction-detection-review-queue.md
[adr021]: docs/adr/021-confidence-scoring-and-provenance.md
[adr022]: docs/adr/022-wiki-markdown-on-disk-obsidian-compatible.md
[adr023]: docs/adr/023-answer-intent-routing.md
[adr024]: docs/adr/024-corrections-first-class-feedback-loop.md
[adr025]: docs/adr/025-truth-accuracy-telemetry.md
[adr026]: docs/adr/026-extended-deletion-cascade.md
[adr027]: docs/adr/027-domain-expansion-policy.md

## Releases

| Version | Date | Highlights |
|---|---|---|
| v0.1.0 | 2026-09-20 | First working version: document ingestion (Tika + PGVector), RAG chat with streaming (Ollama + Spring AI), Spring Security login, quality toolchain, CI/CD |   

## Phasing
| Phase	| Scope	| Status |
|----|----|----|
| 1	| Ingestion + Q&A (insurance & financial docs) |	✅ Complete (v0.1.0) |
| 2	| Structured extraction + renewal alerts + dashboard + deletion + category | 🚧 In Progress |
| 2.5 | Vault foundation: generic entity/fact model, wiki skeleton, Obsidian vault (ADR-015–017) | ✅ Complete — entity/fact model, wiki compiler, markdown vault, provenance validator (ADR-022) |
| 3 | Schema registry (Financial, Medical, ID), wiki compiler, contradiction queue, corrections UI (ADR-018–021, 024) |	🚧 In Progress — wiki compiler, contradiction detection, deletion cascade, fact-tier answers landed; schema registry and corrections UI open |
| 4 | Wiki-aware chat (intent router), telemetry dashboard, recompile endpoint, export/wipe, security hardening (ADR-023, 025) | ⬜ |
| 5 | Domain expansion: Medical deep, Financial deep, timeline pages (ADR-027) | ⬜ |

## Non-Functional Requirements
- 100% local — zero outbound network calls during normal operation
- Q&A response < 10 seconds
- 20-page PDF ingestion < 60 seconds
- Sensitive fields encrypted at rest (AES-256-GCM)
- Works offline (after initial model download)
- LLM ≤ 14B parameters
- Restartable — scheduled checks resume after reboot

## Project Structure
```
src/main/java/com/personavault/
├── PersonaVaultApplication.java
├── config/          ← Security, AI, Async, Storage
├── controller/      ← REST + Thymeleaf controllers
├── service/         ← Ingestion, Extraction, Chat, Renewal, Notification,
│                       FactIngestion, WikiCompiler (+ slugger, renderer, validator, store)
├── repository/      ← JPA repositories
├── entity/          ← Policy, Document, Notification, AlertThreshold, Fact, VaultEntity, WikiPage
└── dto/             ← Request/response records     
```

## Code Quality

The build enforces quality gates via `mvn verify`. All checks must pass before code is considered mergeable.

| Tool | Purpose | Command |
|---|---|---|
| **Spotless** (Palantir) | Code formatting, import ordering | `mvn spotless:apply` (auto-fix) / `mvn spotless:check` |
| **Checkstyle** | Style rules (Javadoc, naming, imports) | runs in `verify` |
| **PMD** | Code smells, unused code, best practices | runs in `verify` |
| **SpotBugs** | Bytecode-level bug detection | runs in `verify` |
| **JaCoCo** | Code coverage (≥80% line, ≥70% branch) | report at `target/site/jacoco/index.html` |
| **Maven Enforcer** | Require Java 21+, Maven 3.9+, no duplicate deps | runs in `validate` |

### Running the Quality Gate

```bash
# Full quality gate (format + style + static analysis + tests + coverage)
mvn verify

# Auto-format code before committing
mvn spotless:apply

# View coverage report in browser
open target/site/jacoco/index.html   # macOS
xdg-open target/site/jacoco/index.html  # Linux   
```

## CI/CD

| Workflow | Trigger | What it does |
|---|---|---|
| **CI** | Push to `main`, PR to `main` | `mvn verify` (full quality gate) + coverage report |
| **Release** | Tag push (`v*`) | Package JAR + create GitHub Release |

## How to Use

1. **Login** — Open http://localhost:8080, enter credentials (default: `admin` / `admin`)
2. **Upload documents** — Go to Documents page, drag-drop PDFs/DOCX/XLSX
3. **Ask questions** — Go to Chat page, type a question in plain English
4. **Get grounded answers** — Responses cite source documents; exact dates/amounts come from the structured database

## Features

### Document Ingestion
- Drag-drop upload with category classification (15 categories)
- Async structured extraction: policy numbers, dates, premiums auto-extracted
- Re-upload: delete old → upload new (clean slate)

### RAG Chat
- Category-filtered retrieval: ask health questions, only search health docs
- Grounded answers with source citations
- "I don't have this information" for out-of-scope questions

### Renewal Alerts
- Daily check at 8:00 AM IST
- Per-type configurable thresholds (Health: 60d, Car: 30d, Life: 90d)
- In-app notifications with verified/unverified distinction

### Document Management
- Browse, filter by category
- Delete with full cascade (vectors, policies, notifications, file)
- Audit trail (soft-deleted rows retained)

### Example Questions

- "When does my health policy renew?"
- "What is my total annual insurance premium?"
- "Summarize my car insurance policy terms"
- "What medical reports do I have from 2026?"

## License
Licensed under [PolyForm Noncommercial 1.0.0](https://polyformproject.org/licenses/noncommercial/1.0.0/). Commercial use requires a licence — write to puneetswarup@gmail.com.