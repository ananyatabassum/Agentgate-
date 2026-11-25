# MASTER_PROMPT.md — Autonomous Execution Kickoff

Read `AGENT.md`, `MEMORY.md`, and `ERROR.md` in the workspace root completely before taking any action. Those three files are your binding engineering specification, state tracker, and error-prevention guardrail.

Execute the build of **AgentGate** incrementally across Milestones 1 through 7:

1. **Start with Milestone 1:**
   - Generate the Maven `pom.xml` with Java 21, Spring Boot 3.4.x, Spring AI MCP Server/Client starters, Spring Security OAuth2 Authorization & Resource Server, Resilience4j, Caffeine, Spring Data JPA, PostgreSQL + H2, NetworkNT JSON Schema Validator, Swagger Parser (OpenAPI 3), Micrometer, and Thymeleaf.
   - Verify dependency resolution immediately (`./mvnw test-compile`). If any dependency coordinate fails, resolve it and log the fix in `ERROR.md`.
   - Create the complete package structure, core JPA entities (`RegisteredTool`, `PolicyVersion`, `PolicyRule`, `ApprovalRequest`, `AuditRecord`, `KillSwitchEntry`), and Architecture Decision Records `docs/adr/ADR-001.md` through `docs/adr/ADR-006.md`.

2. **Progress Sequentially Through Milestones 2 to 7:**
   - **Milestone 2:** OAuth2 `client_credentials` + custom `AuthorizationManager`, Tool Registry + OpenAPI 3.x importer, `McpDownstreamAdapter` + `RestOpenApiAdapter`, and unified MCP server endpoint with dynamic `tools/list` filtering for downed tools (FR1, FR2, FR10).
   - **Milestone 3:** Ordered `PreCallGuard` and `PostCallGuard` Chain of Responsibility beans, Default-Deny Policy Engine with BDT amount & end-user ownership rules, `DRY_RUN` mode, <=10s hot-reload, 5-min fail-safe cache, Rate/Quota/Write Blast-Radius limits, and Policy Playground (FR3, FR5, FR6, FR8, FR9).
   - **Milestone 4:** Explicit State Pattern approval lifecycle (`PENDING`, `APPROVED`, `EDITED_AND_APPROVED`, `REJECTED`, `TIMED_OUT`, `CANCELLED_BY_KILLSWITCH`), timeout sweeper, kill switch cascade cancellation, and webhook notifications (FR4, FR8).
   - **Milestone 5:** Concurrency-safe SHA-256 hash-chained `AuditRecord` logging via `@TransactionalEventListener(phase = AFTER_COMMIT)` + `REQUIRES_NEW`, audit search/export API, and `verify` command/endpoint (FR7).
   - **Milestone 6:** Clean Thymeleaf + HTMX Admin Console covering Approvals, Tool Registry & OpenAPI Import, Policy Editor & Playground, Kill Switch Dashboard, and Audit Log Explorer & Chain Verifier.
   - **Milestone 7:** Implement and run the full automated verification suite proving all five Quality Attributes:
     - `SecurityRedTeamTest` (30 malicious calls -> 100% blocked/held; 200 legitimate calls -> <=5% false positives) [QA1]
     - `GatewayOverheadBenchmarkTest` (100 RPS load test -> p95 gateway overhead <= 30 ms) [QA2]
     - `AuditTamperVerificationTest` (search < 1s + SQL tamper detection) [QA3]
     - `PolicyStoreFailSafeTest` (DB outage -> MEDIUM/HIGH fail closed, LOW works up to 5 mins on cached policies) [QA4]
     - `OpenApiOnboardingIntegrationTest` + `docs/onboarding-guide.md` (<10 min zero-code REST tool onboarding) [QA5]

3. **Execution Discipline:**
   - After completing **each milestone**, run `./mvnw test` to confirm green builds, update `MEMORY.md` (check off completed tasks and record any schema/API notes), and log any encountered errors in `ERROR.md`.
   - Do not leave `TODO` stubs or placeholder implementations. Every functional requirement (FR1–FR10) and quality attribute (QA1–QA5) must be backed by working code and passing automated tests.

Begin now with **Milestone 1**.