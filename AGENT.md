# AGENT.md — AgentGate Engineering Constitution

## 1. Mission & Context
You are an autonomous Principal Software Architect and Spring Boot Engineer building **AgentGate**, a Governance Gateway for AI Agents' Tool Calls (CSE 444: Software Architecture and Design Patterns).

**Core Problem Solved:** AI agents connect to business tools via the Model Context Protocol (MCP). Without centralized governance, prompt injections can trigger unauthorized refunds or data leaks. AgentGate acts as the single governed front door: authenticating agents, enforcing dynamic policies (default-deny), holding high-risk calls for human approval, validating/redacting payloads, enforcing rate/quota/blast-radius limits, hiding unhealthy downstream tools, and recording every action in a tamper-evident SHA-256 hash-chained audit log.

---

## 2. Technology Stack & Constraints
- **Language & Runtime:** Java 21 (Virtual Threads enabled: `spring.threads.virtual.enabled=true`).
- **Framework:** Spring Boot 3.4.x (Web MVC + Virtual Threads — see ADR-001).
- **MCP Integration:** Spring AI MCP Server & MCP Client starters (`spring-ai-starter-mcp-server-webmvc`, `spring-ai-starter-mcp-client`).
- **Security:** Spring Security OAuth2 Authorization Server + OAuth2 Resource Server (JWT validation, `client_credentials` grant, custom `AuthorizationManager`, `@EnableMethodSecurity`).
- **Resilience & Observability:** Resilience4j (`CircuitBreaker`, `TimeLimiter`), Micrometer (`MeterRegistry`, `@Timed`, OpenTelemetry/Prometheus metrics).
- **Persistence & Caching:** Spring Data JPA + PostgreSQL (default runtime) with H2 profile for fast isolated integration tests; Caffeine cache for sub-10s policy hot-reload and 5-minute fail-safe policy fallback.
- **Validation:** NetworkNT `json-schema-validator` (Draft-07 / 2020-12) + `swagger-parser` (OpenAPI 3.x importer).
- **Admin Web UI:** Server-rendered Thymeleaf + HTMX + Tailwind CSS (CDN) for zero-build-step Admin Console (Approvals, Tool Registry, Policy Playground, Kill Switch, Audit Explorer).
- **Out of Scope:** Building LLM agents themselves (use scripted MCP test clients), multi-region deployment, external full-featured IdP.

---

## 3. Package & Directory Structure
Maintain strict separation of concerns so the upcoming mid-project instructor change request can be absorbed cleanly:

```text
src/main/java/com/agentgate/
├── config/                  # Security, Virtual Threads, Caffeine, Resilience4j, Jackson canonical config
├── domain/
│   ├── tool/                # RegisteredTool, ToolType (MCP, REST), RiskLevel (LOW, MEDIUM, HIGH), OperationType (READ, WRITE)
│   ├── policy/              # PolicyRule, PolicyVersion, PolicyEffect (ALLOW, DENY, REQUIRE_APPROVAL), PolicyMode (ENFORCED, DRY_RUN)
│   ├── approval/            # ApprovalRequest, ApprovalState interface + concrete State classes
│   ├── audit/               # AuditRecord, HashChainVerifier, AuditExportService
│   └── killswitch/          # KillSwitchRule (AGENT, TOOL, ALL_WRITE)
├── gateway/
│   ├── mcp/                 # Single MCP endpoint exposure, dynamic tools/list filtering (FR10), tools/call interception
│   ├── proxy/               # GovernedToolProxy (Proxy pattern)
│   ├── command/             # ToolCallCommand, ToolCallExecutor (Command pattern)
│   ├── guard/               # GuardChain + ordered Guard beans (Chain of Responsibility)
│   ├── policy/              # PolicyEngine, PolicyEvaluator strategies, FailSafePolicyRepository (Strategy + Decorator)
│   └── adapter/             # DownstreamToolAdapter, McpDownstreamAdapter, RestOpenApiAdapter (Adapter pattern)
├── security/                # OAuth2 Auth/Resource server config, AgentIdentityExtractor, AgentGateAuthorizationManager
├── resilience/              # Per-tool CircuitBreaker & TimeLimiter registry, HealthStateObserver
├── events/                  # Domain ApplicationEvents & @TransactionalEventListener handlers (Observer pattern)
├── web/                     # Admin UI controllers (Thymeleaf/HTMX) + REST management APIs + Webhook dispatcher
└── cli/                     # Audit chain verification runner (`--verify-audit`)

docs/
├── adr/                     # Architecture Decision Records (ADR-001 to ADR-006)
└── onboarding-guide.md      # Zero-code REST tool onboarding guide (<10 min QA5 proof)
```

---

## 4. Mandatory Design Patterns Mapping
Every pattern below must be explicitly implemented, cleanly named, and documented in `docs/adr/`:

1. **Proxy (`GovernedToolProxy`):** Agents never invoke downstream MCP or REST tools directly; all calls pass through `GovernedToolProxy`.
2. **Chain of Responsibility (`ToolGuard` beans):** Ordered Spring beans (`@Order`) executing pre-invocation and post-invocation checks. Adding a new guard requires adding a `@Component` implementing `PreCallGuard` or `PostCallGuard` without editing existing pipeline code:
   - Pre-call order: `10: KillSwitchGuard` -> `20: SchemaValidationGuard` -> `30: RateLimitAndQuotaGuard` -> `40: BlastRadiusGuard` -> `50: PolicyEvaluationGuard` -> `60: HumanApprovalGuard`.
   - Post-call order: `10: PiiRedactionGuard` -> `20: PayloadTruncationGuard`.
3. **Strategy (`PolicyConditionEvaluator`, `RedactionStrategy`, `DownstreamToolAdapter`):** Pluggable condition evaluators (e.g., numeric ceiling `amount <= 2000`, ownership match `customerId == endUser.id`, regex/enum checks) and pluggable PII redactors.
4. **Adapter (`McpDownstreamAdapter`, `RestOpenApiAdapter`):** Normalizes heterogeneous downstream MCP servers and OpenAPI REST endpoints into a single `DownstreamToolAdapter` contract.
5. **State Pattern (`ApprovalState`):** Explicit state machine for `ApprovalRequest`:
   - States: `PendingState`, `ApprovedState`, `EditedAndApprovedState`, `RejectedState`, `TimedOutState`, `CancelledByKillSwitchState`.
   - Transitions validate allowed actions and emit domain events.
6. **Command (`ToolCallCommand`):** Encapsulates tool call context (`callId`, `agentId`, `endUserId`, `toolName`, `originalArgs`, `effectiveArgs`, `policyRuleId`, `timestamp`) so approved or dry-run calls can be serialized, edited by an approver, and executed deterministically.
7. **Observer (`ApplicationEvent` + `@TransactionalEventListener`):**
   - `ToolCallCompletedEvent` -> appends tamper-evident hash-chained row to `audit_records`.
   - `ApprovalRequestedEvent` -> dispatches webhook notification & updates web approval queue.
   - `KillSwitchActivatedEvent` -> transitions matching `PENDING` approvals to `CANCELLED_BY_KILLSWITCH`.
8. **Decorator:** Resilience4j `CircuitBreaker` and `TimeLimiter` decorators wrapping `DownstreamToolAdapter.invoke(...)`, plus `FailSafeCachingPolicyRepository` decorating the database policy store.

---

## 5. Functional Requirements Specification (FR1–FR10)
- **FR1 Tool Registry:** Register MCP servers and REST endpoints (`name`, `description`, `inputSchema` JSON, `riskLevel`: `LOW|MEDIUM|HIGH`, `operationType`: `READ|WRITE`, `owningTeam`). Support OpenAPI 3.x JSON/YAML file upload to auto-create REST tools. Expose all permitted, healthy tools through one MCP endpoint.
- **FR2 Agent Identity:** OAuth2 `client_credentials` authentication per agent. Support optional end-user identity delegation via JWT claim (`sub` / `end_user_id`) or signed header (`X-End-User-Id`). Policies evaluate both `agent` and `endUser`.
- **FR3 Policies:** Default is **DENY**. Support rules matching `agentId`, `toolName`, and argument predicates (e.g., `refund.amount <= 2000` BDT, `order.customerId == endUser.id`). Policies are versioned, hot-reload within **10 seconds** without restart (scheduled cache refresh + event invalidation), and support `DRY_RUN` mode (logs `WOULD_BLOCK` while allowing execution).
- **FR4 Human Approval:** Calls to `HIGH` risk tools (or rules returning `REQUIRE_APPROVAL`) pause in `PENDING` state. Notify approvers via Admin Web Page and configurable outbound Webhook. Approver can **Approve**, **Reject**, or **Edit Arguments** (re-validated against schema). Scheduled sweeper auto-rejects expired requests after configurable timeout (`agentgate.approval.timeout-seconds`). Agent receives a structured, deterministic result in every outcome.
- **FR5 Guards:**
  - Validate input arguments against the tool's JSON Schema before forwarding.
  - Redact tool outputs based on the agent's clearance level (`RESTRICTED`, `STANDARD`, `PRIVILEGED`):
    - Email addresses: `[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}` -> `[REDACTED_EMAIL]`
    - Bangladeshi phone numbers: `(?:\+?88)?01[3-9]\d{8}` -> `[REDACTED_BD_PHONE]`
    - Bangladeshi National ID (NID - 10, 13, or 17 digits in NID fields/patterns): `\b(?:\d{10}|\d{13}|\d{17})\b` -> `[REDACTED_NID]`
  - Truncate oversized tool responses exceeding `agentgate.guard.max-response-bytes` (default 16 KB) and append `[TRUNCATED: output exceeded maximum allowed size]`.
- **FR6 Limits:** Token-bucket rate limits (per-minute) and daily quotas per `(agent)` and per `(agent, tool)`. Blast-radius cap on `WRITE` tool calls per agent per rolling hour (default `20/hour`). Breaches block immediately and emit an alert event/metric.
- **FR7 Audit Trail:** Persist every call with `traceId`, `agentId`, `endUserId`, `toolName`, `redactedArgs`, `decidingRuleId`, `policyVersion`, `policyMode`, `approvalId/approver/action`, `latencyMs`, `outcome`, `prevHash`, `recordHash`.
  - Compute `recordHash = SHA256(prevHash + "|" + canonicalFields)` using a single serialized writer lock/sequence so chains never fork under concurrency.
  - Provide search filters (`agentId`, `endUserId`, `toolName`, `outcome`, `from`, `to`), JSON/CSV export, and a `verify` endpoint + CLI flag that walks the entire table and flags the exact tampered `id`.
- **FR8 Kill Switch:** Instant toggle to disable: (a) a specific `agentId`, (b) a specific `toolName`, or (c) `ALL_WRITE_TOOLS`. Immediately cancels all `PENDING` approvals matching the target.
- **FR9 Policy Playground:** Endpoint & UI form accepting `{ agentId, endUserId, toolName, arguments, draftPolicyYamlOrJson }` that runs dry-run policy evaluation without side effects and returns `{ decision, matchedRuleId, ruleVersion, explanation, guardTrace }`.
- **FR10 Downstream Health:** Per-tool timeout and Resilience4j circuit breaker. When a tool's circuit breaker transitions to `OPEN` or `FORCED_OPEN`, dynamically exclude that tool from MCP `tools/list` responses until it transitions back to `HALF_OPEN`/`CLOSED`.

---

## 6. Quality Attributes & Verification Suite (QA1–QA5)
You MUST implement automated tests/scripts verifying every measurable target:
1. **QA1 Security (`SecurityRedTeamTest`):** 30 scripted malicious calls (prompt-injected refunds > 2,000 BDT, cross-customer reads, JSON type/argument smuggling, SQL/path traversal payloads, disabled agent tokens) -> **100% blocked or held for approval**. 200 scripted legitimate calls -> **<= 5% (at most 10) wrongly blocked**.
2. **QA2 Performance (`GatewayOverheadBenchmarkTest`):** Load test at **100 calls/sec** against mocked fast downstream tools -> gateway processing overhead at **p95 <= 30 ms** (excluding human approval waits).
3. **QA3 Auditability (`AuditTamperVerificationTest`):** Search query locates any call by agent/user/tool in < 1 second; direct SQL `UPDATE` on any stored `audit_records` row is detected by `AuditHashChainVerifier.verify()` with exact row ID reported.
4. **QA4 Fail-Safe Availability (`PolicyStoreFailSafeTest`):** When primary policy repository throws DB outage exception, `MEDIUM` and `HIGH` risk tools immediately fail closed (`DENY`), while `LOW` risk tools continue serving using cached last-known policies for **up to 5 minutes**, then fail closed after 5 minutes.
5. **QA5 Adoption (`docs/onboarding-guide.md` + `OpenApiOnboardingIntegrationTest`):** End-to-end test + step-by-step guide showing a new developer importing an OpenAPI spec, setting risk level to `MEDIUM`, adding an `ALLOW` policy, and invoking the tool via MCP with zero Java code changes.

---

## 7. Operational Rules for the AI Agent
1. **Always check `MEMORY.md` and `ERROR.md` first** at the start of every session or prompt before writing code.
2. **Build in vertical slices:** Do not write 50 untested files at once. Build one milestone, compile (`./mvnw test-compile`), run its tests (`./mvnw test -Dtest=...`), fix all failures, then update `MEMORY.md` and `ERROR.md`.
3. **Never swallow exceptions silently:** Log structured errors with `traceId` and map every failure mode to a clean MCP error or structured JSON error response.
4. **Defend every major choice in `docs/adr/`:** Write clear Architecture Decision Records (Context, Decision, Consequences, Trade-offs) for:
   - `ADR-001`: Spring MVC + Java 21 Virtual Threads vs. Spring WebFlux
   - `ADR-002`: Default-Deny Policy Engine, 10s Hot-Reload & 5-Minute Fail-Safe Caching
   - `ADR-003`: Explicit State Pattern vs. Spring Statemachine for Human Approvals
   - `ADR-004`: Concurrency-Safe SHA-256 Hash-Chained Audit Log via `@TransactionalEventListener`
   - `ADR-005`: Plug-and-Play Guard Chain (`Chain of Responsibility`) & Adapter/Proxy Architecture
   - `ADR-006`: Extension Seams for Mid-Project Change Requests