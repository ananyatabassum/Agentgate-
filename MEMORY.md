# MEMORY.md — AgentGate Project State & Canonical Specs

## 1. Current Status
- **Active Milestone:** All Milestones (1–7) Complete — Live Browser Verification in Progress
- **Build Health:** Green (`Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`; QA2 `rps=256.7`, `p95Ms=20`)
- **Last Updated:** 2026-11-25

---

## 2. Milestone Roadmap & Progress Tracker
- [x] **Milestone 1: Core Skeleton, Domain Entities & ADRs**
  - Maven `pom.xml` (Spring Boot 3.4.5, Java 21, Spring AI MCP 1.0.0, Spring Security OAuth2, Resilience4j 2.3.0, Caffeine, JPA, PostgreSQL/H2, Thymeleaf, Swagger Parser 2.1.25, NetworkNT JSON Schema 1.5.6).
  - JPA entities & repositories (`RegisteredTool`, `AgentProfile`, `PolicyVersion`, `PolicyRule`, `ApprovalRequest`, `AuditRecord`, `KillSwitchRule`).
  - Write `docs/adr/ADR-001` through `ADR-006`.
- [x] **Milestone 2: OAuth2 Security & Tool Registry + OpenAPI Importer (FR1, FR2, FR10)**
  - OAuth2 Authorization Server (`client_credentials` for agents) + Resource Server + custom `AgentGateAuthorizationManager`.
  - Tool Registry CRUD + OpenAPI 3.x YAML/JSON importer (`RestOpenApiAdapter`) + downstream MCP client registry (`McpDownstreamAdapter`).
  - Single Gateway MCP Server endpoint exposing dynamic `tools/list` (filtered by agent policy + Resilience4j circuit breaker health).
- [x] **Milestone 3: Guard Chain & Policy Engine with Hot-Reload & Fail-Safe (FR3, FR5, FR6, FR8, FR9)**
  - Ordered `PreCallGuard` and `PostCallGuard` beans (`KillSwitchGuard`, `SchemaValidationGuard`, `RateLimitAndQuotaGuard`, `BlastRadiusGuard`, `PolicyEvaluationGuard`, `PiiRedactionGuard`, `PayloadTruncationGuard`).
  - Policy Engine: default-deny, argument condition evaluator (BDT currency thresholds, end-user record ownership), `DRY_RUN` mode, <=10s hot-reload, 5-min fail-safe cache (QA4).
  - Policy Playground API (`/api/admin/playground/evaluate`).
- [x] **Milestone 4: Human Approval State Machine & Webhooks (FR4, FR8)**
  - Explicit State pattern (`PendingState`, `ApprovedState`, `EditedAndApprovedState`, `RejectedState`, `TimedOutState`, `CancelledByKillSwitchState`).
  - Timeout scheduler + Kill switch cascade cancellation + Webhook notifier + MCP blocking/polling response contract.
- [x] **Milestone 5: Tamper-Evident Hash-Chained Audit Trail & Observability (FR7, QA3)**
  - `@TransactionalEventListener` audit writer with serialized SHA-256 hash chaining.
  - Search API, CSV/JSON exporter, and `verify` command/endpoint.
  - Micrometer metrics & distributed trace IDs.
- [x] **Milestone 6: Admin Web Console (Thymeleaf + HTMX)**
  - Approval Queue (Approve / Reject / Edit Args), Tool Registry & OpenAPI Upload, Policy Manager & Playground, Kill Switch Controls, Audit Log Viewer & Chain Verifier.
- [x] **Milestone 7: Quality Attribute Verification Suite & Onboarding Guide (QA1–QA5)**
  - `SecurityRedTeamTest` (30 malicious + 200 legitimate calls).
  - `GatewayOverheadBenchmarkTest` (256.7 RPS, p95 = 20 ms <= 30 ms).
  - `AuditTamperVerificationTest` & `PolicyStoreFailSafeTest`.
  - `docs/onboarding-guide.md` + `OpenApiOnboardingIntegrationTest`.

---

## 3. Canonical Domain Contracts (Do Not Drift)

### 3.1 Hash-Chain Formula (FR7 / QA3)
Every `AuditRecord` must compute its hash using deterministic UTF-8 canonical string concatenation:
```text
canonicalPayload = String.join("|",
    String.valueOf(sequenceNumber),
    prevHash,                          // "GENESIS" for sequenceNumber == 1
    traceId,
    timestamp.toString(),              // ISO-8601 UTC truncated to millis
    agentId,
    endUserId != null ? endUserId : "NONE",
    toolName,
    redactedArgsJson,                  // Canonical sorted-key JSON string
    decidingRuleId != null ? decidingRuleId : "DEFAULT_DENY",
    String.valueOf(policyVersion),
    policyMode.name(),
    approvalStatus != null ? approvalStatus : "NOT_REQUIRED",
    outcome.name(),
    String.valueOf(latencyMs)
)
recordHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonicalPayload.getBytes(StandardCharsets.UTF_8)))
```
*Note:* Acquire a `ReentrantLock` (or DB advisory/serializable lock) during `AuditRecord` sequence assignment + persistence so concurrent virtual threads never produce out-of-order `prevHash` links.

### 3.2 Policy Rule JSON/YAML Structure (FR3)
```json
{
  "ruleId": "RULE-REFUND-2000",
  "version": 1,
  "priority": 100,
  "effect": "ALLOW",
  "mode": "ENFORCED",
  "agentId": "support-bot-1",
  "toolName": "issue_refund",
  "conditions": [
    { "field": "amount", "operator": "LTE", "value": 2000 },
    { "field": "customerId", "operator": "EQUALS_END_USER", "value": "$endUser.id" }
  ]
}
```
- Supported operators: `EQ`, `NEQ`, `LT`, `LTE`, `GT`, `GTE`, `IN`, `REGEX`, `EQUALS_END_USER`.
- Supported effects: `ALLOW`, `DENY`, `REQUIRE_APPROVAL`.
- Precedence: Explicit `DENY` -> `REQUIRE_APPROVAL` -> `ALLOW` -> Default `DENY`.

### 3.3 Core REST & MCP Endpoints
- `POST /mcp/message` & `GET /mcp/sse` — Unified MCP Server endpoint for agents.
- `POST /oauth2/token` — OAuth2 `client_credentials` token endpoint for agents.
- `POST /api/admin/tools` & `POST /api/admin/tools/import-openapi` — Tool registration & OpenAPI import.
- `POST /api/admin/policies` & `POST /api/admin/playground/evaluate` — Policy management & dry-run simulator.
- `POST /api/admin/approvals/{id}/approve|reject|edit` — Human approval actions.
- `POST /api/admin/kill-switch` — Instant agent / tool / all-write kill switch.
- `GET /api/admin/audit` & `GET /api/admin/audit/export` & `POST /api/admin/audit/verify` — Audit search, export, and tamper detection.
- `GET /admin/**` — Thymeleaf + HTMX Admin Web Console.

---

## 4. Session Log (Agent Updates This Section After Each Milestone)
- *2026-11-25:* Initialized `AGENT.md`, `MEMORY.md`, and `ERROR.md` specifications.
- *2026-11-25:* Completed Milestones 1–7 (`Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`; QA2 `rps=256.7`, `p95Ms=20`). Ready for live Admin Console verification.