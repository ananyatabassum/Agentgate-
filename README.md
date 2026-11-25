# AgentGate — Governance Gateway for AI Agents' Tool Calls

> **Live Project:** *Pending cloud deployment — click below to deploy `ananyatabassum/Agentgate-` on Render and obtain your public HTTPS URL:*
>
> [![Deploy to Render](https://render.com/images/deploy-to-render-button.svg)](https://render.com/deploy?repo=https://github.com/ananyatabassum/Agentgate-)

**AgentGate** is a centralized Governance Gateway built with **Java 21 (Virtual Threads)**, **Spring Boot 3.4.5**, **Spring AI MCP (1.0.0)**, **Spring Security OAuth2 Authorization & Resource Server**, **Resilience4j**, **Caffeine**, **NetworkNT JSON Schema Validator**, **Swagger Parser**, and **Thymeleaf + HTMX**.

## Key Capabilities (FR1–FR10)
- **Unified MCP Gateway (`POST /mcp/message`, `GET /mcp/sse`)**: Single governed front door exposing healthy, permitted MCP & REST tools with dynamic `tools/list` filtering.
- **Zero-Code OpenAPI 3.x Onboarding (`POST /api/admin/tools/import-openapi`)**: Auto-registers REST endpoints and JSON Schemas from OpenAPI YAML/JSON specs (see [docs/onboarding-guide.md](docs/onboarding-guide.md)).
- **OAuth2 Agent Identity & End-User Delegation (`POST /oauth2/token`)**: Per-agent `client_credentials` JWTs, immediate disabled-agent revocation (`AgentGateAuthorizationManager`), and `end_user_id` / `X-End-User-Id` delegation.
- **Default-Deny Policy Engine & Playground (`POST /api/admin/playground/evaluate`)**: Precedence `DENY > REQUIRE_APPROVAL > ALLOW > DEFAULT_DENY`, BDT amount thresholds, end-user ownership predicates, `DRY_RUN` (`WOULD_BLOCK`), <= 10s hot-reload, and 5-minute fail-safe availability for `LOW` risk tools.
- **Plug-and-Play Guard Chain**: Ordered `PreCallGuard` (`KillSwitchGuard` -> `SchemaValidationGuard` -> `RateLimitAndQuotaGuard` -> `BlastRadiusGuard` -> `PolicyEvaluationGuard` -> `HumanApprovalGuard`) and `PostCallGuard` (`PiiRedactionGuard` -> `PayloadTruncationGuard`) beans.
- **Human-in-the-Loop Approvals (`ApprovalState`)**: Explicit State Pattern (`PENDING`, `APPROVED`, `EDITED_AND_APPROVED` with schema re-validation, `REJECTED`, `TIMED_OUT`, `CANCELLED_BY_KILLSWITCH`), timeout sweeper, kill-switch cascade cancellation, and webhook notifications.
- **Tamper-Evident SHA-256 Hash-Chained Audit Trail**: Concurrency-safe linear hash chaining (`ReentrantLock` + `REQUIRES_NEW` + canonical sorted-key JSON), search/CSV/JSON export, and integrity verification (`POST /api/admin/audit/verify` or `--verify-audit`).
- **Admin Web Console (`/admin/**`)**: Server-rendered Thymeleaf + HTMX + Tailwind CSS console.

## Quick Start

### Run Locally with H2 In-Memory Database
```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=h2
```
Open `http://localhost:8080/admin` (default admin credentials: `admin` / `admin123`).

### Run with PostgreSQL (Default Profile)
Configure `AGENTGATE_DB_URL`, `AGENTGATE_DB_USER`, `AGENTGATE_DB_PASSWORD`, then run:
```bash
./mvnw spring-boot:run
```

### Verify Audit Hash Chain via CLI
```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments="--verify-audit"
```

### Run Automated Verification Suite (Milestones 1–6 & QA1–QA5)
```bash
./mvnw test
```

## Architecture Decision Records
- [ADR-001: Spring MVC + Java 21 Virtual Threads vs. Spring WebFlux](docs/adr/ADR-001.md)
- [ADR-002: Default-Deny Policy Engine, 10s Hot-Reload & 5-Minute Fail-Safe Caching](docs/adr/ADR-002.md)
- [ADR-003: Explicit State Pattern vs. Spring Statemachine for Human Approvals](docs/adr/ADR-003.md)
- [ADR-004: Concurrency-Safe SHA-256 Hash-Chained Audit Log via `@TransactionalEventListener`](docs/adr/ADR-004.md)
- [ADR-005: Plug-and-Play Guard Chain & Adapter/Proxy Architecture](docs/adr/ADR-005.md)
- [ADR-006: Extension Seams for Mid-Project Change Requests](docs/adr/ADR-006.md)
