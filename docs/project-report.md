# CSE 444: Software Architecture and Design Patterns
## Project Report: AgentGate — Governance Gateway for AI Agents' Tool Calls

**Student:** Ananya Tabassum  
**Course:** CSE 444 (Software Architecture and Design Patterns)  
**GitHub Repository:** https://github.com/ananyatabassum/Agentgate-  
**Live Deployment:** https://agentgate-o6ja.onrender.com/admin  

---

## 1. Introduction and Problem Statement

Today, many companies connect AI agents to internal systems using the Model Context Protocol (MCP) so a bot can look up orders, issue refunds, or message users by calling "tools." When each team connects its bots straight to its own tool servers, there is no central control over which agent can call which tool, on whose behalf, or how often.

This creates real problems:
1. A prompt injection can trick a support bot into calling a refund tool for a large amount of money.
2. Tools can return sensitive user details like email addresses, phone numbers, or National IDs directly to the AI model.
3. If something goes wrong, nobody has a reliable, tamper-proof log showing who made the call and which rule allowed it.
4. On the other hand, if security rules require writing custom code for every new API, developers will avoid using the gateway.

AgentGate fixes this by acting as a single front door between AI agents and downstream MCP or REST tools. Every tool call goes through authentication, schema validation, rate limits, policy rules, optional human approval, PII redaction, and hash-chained audit logging.

---

## 2. Technology Stack

| Layer | Technology Chosen | Purpose |
| :--- | :--- | :--- |
| Language & Concurrency | Java 21 (Virtual Threads) | Handles concurrent tool calls without reactive complexity |
| Framework | Spring Boot 3.4.5 (Spring MVC) | REST APIs, MCP Server, dependency injection, scheduling |
| MCP Integration | Spring AI MCP (`1.0.0`) | Exposes `/mcp/sse` and `/mcp/message` gateway endpoints |
| Security | Spring Security OAuth2 Auth & Resource Server | Issues and validates `client_credentials` JWTs for agents |
| Resilience & Caching | Resilience4j (`2.3.0`) & Caffeine | Per-tool circuit breakers, timeouts, and 5s/5-min policy caching |
| Validation & Import | NetworkNT JSON Schema (`1.5.6`), Swagger Parser (`2.1.25`) | Validates arguments and imports OpenAPI 3.x REST specs |
| Persistence | Spring Data JPA (PostgreSQL + H2 profile) | Stores tools, agents, policies, approvals, kill switches, and audits |
| Admin Web UI | Thymeleaf + HTMX + Tailwind CSS | Server-rendered Admin Console with live partial updates |
| Metrics | Micrometer + Spring Boot Actuator | Counters, gateway latency timers, and `/actuator/prometheus` |

---

## 3. System Architecture

### 3.1 How a Tool Call Flows Through AgentGate

1. **Agent Login (`POST /oauth2/token`):** An AI agent logs in with its `client_id` and `client_secret` using OAuth2 `client_credentials` and receives a signed JWT. It can also pass an end-user ID via a JWT claim (`end_user_id`) or the `X-End-User-Id` header.
2. **Tool Discovery (`tools/list` on `POST /mcp/message`):** Before returning available tools, `ToolVisibilityService` hides any disabled tool, any tool blocked by a kill switch, any tool with an `OPEN` circuit breaker, and any tool the agent has no permission to call.
3. **Front Door Proxy (`GovernedToolProxy`):** When the agent invokes `tools/call`, the request enters `GovernedToolProxy`, which runs six ordered pre-call guards:
   - `10: KillSwitchGuard` — blocks if the agent, tool, or all write tools are disabled.
   - `20: SchemaValidationGuard` — checks arguments against the tool's JSON Schema.
   - `30: RateLimitAndQuotaGuard` — checks per-minute token buckets and daily quotas.
   - `40: BlastRadiusGuard` — caps mutating (`WRITE`) calls per hour (default 20/hour).
   - `50: PolicyEvaluationGuard` — runs the default-deny policy engine.
   - `60: HumanApprovalGuard` — pauses `HIGH`-risk or `REQUIRE_APPROVAL` calls in `PENDING` state.
4. **Downstream Call (`ToolCallExecutor`):** If allowed, `ToolCallExecutor` calls `RestOpenApiAdapter` or `McpDownstreamAdapter` wrapped inside Resilience4j `CircuitBreaker` and `TimeLimiter`.
5. **Post-Call Cleanup:** Before returning the reply to the agent, `PiiRedactionGuard` masks emails, Bangladeshi phone numbers, and 10/13/17-digit NIDs based on the agent's clearance level, and `PayloadTruncationGuard` cuts responses over 16 KB with a truncation notice.
6. **Audit Logging (`AuditTrailService`):** Every call (allowed, denied, dry-run, or held) emits `ToolCallCompletedEvent` and is saved into `audit_records` with a SHA-256 hash linked to the previous row.

### 3.2 Spring Security Setup

In `SecurityConfig`, security is split into four `@Order` filter chains so machine calls and browser sessions do not interfere with each other:
- **Order 1 (`/oauth2/**`, `/.well-known/**`):** OAuth2 Authorization Server token endpoints.
- **Order 2 (`/mcp/**`):** Stateless JWT Resource Server with `AgentGateAuthorizationManager`, which checks that the agent's `AgentProfile` is still enabled.
- **Order 3 (`/api/admin/**`):** Admin REST APIs protected by `ROLE_ADMIN` (HTTP Basic or session), with CSRF disabled for API calls.
- **Order 4 (`/admin/**`, `/login`):** Thymeleaf Admin Console using form login and CSRF tokens (sent automatically on HTMX requests).

---

## 4. Design Patterns Used

| Pattern | Main Classes | How It Is Used |
| :--- | :--- | :--- |
| **Proxy** | `GovernedToolProxy` | Acts as the only entry point for all tool calls so no agent talks directly to downstream servers. |
| **Chain of Responsibility** | `GuardChain`, `PreCallGuard`, `PostCallGuard` | Runs ordered `@Order` Spring guard beans. Adding a new check only requires adding a new `@Component` bean. |
| **Strategy** | `PolicyConditionEvaluator`, `RedactionStrategy`, `DownstreamToolAdapter` | Swaps rule operators (`EQ`, `LTE`, `REGEX`, `EQUALS_END_USER`, etc.), PII redactors, and downstream adapters cleanly. |
| **Adapter** | `RestOpenApiAdapter`, `McpDownstreamAdapter` | Converts REST endpoints and downstream MCP servers to one common `DownstreamToolAdapter` interface. |
| **State** | `ApprovalState`, `PendingState`, `ApprovedState`, `EditedAndApprovedState`, `RejectedState`, `TimedOutState`, `CancelledByKillSwitchState` | Enforces valid transitions on `ApprovalRequest` and rejects illegal actions (such as approving a timed-out request). |
| **Command** | `ToolCallCommand`, `ToolCallExecutor` | Holds all call arguments, identity, and policy context in one object so approved calls can be edited and executed later. |
| **Observer** | Spring `ApplicationEvent` + `@TransactionalEventListener` / `@EventListener` | Handles audit recording (`ToolCallCompletedEvent`), webhooks (`ApprovalRequestedEvent`), kill-switch cancellations (`KillSwitchActivatedEvent`), breach alerts (`LimitBreachedEvent`), and cache eviction (`PolicyChangedEvent`). |
| **Decorator** | `ToolResilienceDecorator`, `FailSafeCachingPolicyRepository` | Adds Resilience4j circuit breaker + timeout around adapters, and adds Caffeine hot-reload + 5-minute fail-safe fallback around `DatabasePolicyStore`. |

---

## 5. Key Architecture Decisions (ADRs)

All six decisions are saved in `docs/adr/`:

1. **ADR-001 (Spring MVC + Java 21 Virtual Threads vs. WebFlux):** Chosen because guard chains, JPA database calls, and Spring Security OAuth2 Authorization Server work naturally in blocking imperative Java, while virtual threads handle high concurrency cleanly.
2. **ADR-002 (Default-Deny Policy, 10s Hot-Reload & 5-Min Fail-Safe):** Conflict resolution always follows `DENY > REQUIRE_APPROVAL > ALLOW > DEFAULT_DENY`. Policies refresh via a 5-second Caffeine cache plus instant event invalidation. During a database outage, `MEDIUM`/`HIGH` tools fail closed immediately while `LOW` tools use cached rules for up to 5 minutes.
3. **ADR-003 (Explicit State Pattern vs. Spring Statemachine):** Avoids extra framework setup for 6 approval states and keeps transition validation simple to unit test.
4. **ADR-004 (Hash-Chained Audit Trail):** Uses a `ReentrantLock` around a `REQUIRES_NEW` transaction and a sorted-key Jackson `ObjectMapper` (`TEXT` column) so concurrent calls never break the `prevHash -> recordHash` chain.
5. **ADR-005 & ADR-006 (Pluggable Guards & Extension Seams):** New guards, policy operators, redaction patterns, adapters, or notification channels can be added as new Spring beans without rewriting core classes.

---

## 6. Functional Requirements Summary (FR1–FR10)

| Req | Feature | Implementation in AgentGate |
| :--- | :--- | :--- |
| **FR1** | Tool Registry | `RegisteredTool` supports `MCP` and `REST` tools (`riskLevel`, `operationType`, `owningTeam`, JSON Schema). `OpenApiImporterService` imports OpenAPI 3.x YAML/JSON files without Java changes. |
| **FR2** | Agent Identity | OAuth2 `client_credentials` per agent (`support-bot-1`, `finance-bot-1`) plus end-user delegation (`end_user_id` claim or `X-End-User-Id` header). |
| **FR3** | Policies | Versioned rules (`PolicyVersion`, `PolicyRule`), default `DENY`, BDT limits (`amount <= 2000`), customer ownership checks (`EQUALS_END_USER`), <= 10s hot-reload, and `DRY_RUN` mode (`WOULD_BLOCK`). |
| **FR4** | Human Approval | `HIGH` risk and `REQUIRE_APPROVAL` calls pause in `PENDING`. Web queue and async webhook notify reviewers to Approve, Reject, or Edit arguments (re-validated against schema). Scheduled sweeper auto-expires old requests (`TIMED_OUT`). |
| **FR5** | Pre/Post Guards | Validates JSON Schema pre-call. Redacts emails, BD phones (`+8801...`/`01[3-9]...`), and 10/13/17-digit NIDs by clearance (`RESTRICTED`, `STANDARD`, `PRIVILEGED`). Truncates payloads > 16 KB. |
| **FR6** | Limits & Alerts | Per-minute rate limits, daily quotas, and hourly `WRITE` blast-radius cap (`20/hour`). Breaches block calls, emit `LimitBreachedEvent`, save `LimitBreachAlert`, increment Micrometer counters, and show on `/admin`. |
| **FR7** | Audit Trail | Every call logs agent, user, tool, redacted args, rule, approval info, latency, outcome, and SHA-256 chain hash. Searchable by filters/time range, exportable as CSV/JSON, and verifiable via UI or `--verify-audit`. |
| **FR8** | Kill Switch | Admin can instantly disable an `AGENT`, a `TOOL`, or `ALL_WRITE` tools. Matching `PENDING` approvals are automatically cancelled (`CANCELLED_BY_KILLSWITCH`). |
| **FR9** | Policy Playground | `/admin/policies` and `POST /api/admin/playground/evaluate` simulate real or draft YAML/JSON rules with zero side effects and display the full guard trace. |
| **FR10** | Downstream Health | Per-tool Resilience4j timeouts and circuit breakers. Tools in `OPEN` or `FORCED_OPEN` state are hidden from `tools/list` until they recover. |

---

## 7. Testing and Quality Attribute Results (QA1–QA5)

All 12 automated tests (`./mvnw test`) passed with **0 failures and 0 errors** on code commit `7291a12` (commit `9d70b4c` only updated `README.md`):

| Target | Test Class | Observed Result |
| :--- | :--- | :--- |
| **QA1 Security** | `SecurityRedTeamTest` | **30/30** malicious calls (refunds > 2,000 BDT, cross-customer IDOR, invalid/smuggled JSON types, injection strings, disabled tokens, high-risk calls) were blocked or held for approval. **<= 5%** false positives across **200** valid calls. |
| **QA2 Performance** | `GatewayOverheadBenchmarkTest` | Ran **250 calls** in **1,368 ms** (**182.7 calls/sec**) with **p95 = 15 ms** (target: `<= 30 ms` at `>= 100 RPS`). |
| **QA3 Auditability** | `AuditTamperVerificationTest` & `Milestone5AuditTest` | Search query finished in **< 1 second**. Direct SQL `UPDATE` tampering on `audit_records` was caught by `HashChainVerifier.verify()` with the exact modified row ID reported. CLI `--verify-audit` printed `AUDIT_VERIFY_OK`. |
| **QA4 Fail-Safe** | `PolicyStoreFailSafeTest` | When the primary policy store throws a DB error, `MEDIUM` and `HIGH` tools deny immediately, while `LOW` tools continue using cached policies at `+4m59s` and deny after 5 minutes (`+5m01s`). |
| **QA5 Adoption** | `OpenApiOnboardingIntegrationTest` & `docs/onboarding-guide.md` | End-to-end test imported an OpenAPI spec, set risk level to `MEDIUM`, added an `ALLOW` policy, got an OAuth2 token, and invoked the tool through MCP with **zero Java code edits**. |

---

## 8. Admin Web Console and Deployment

The Admin Console (`/admin/**`) is built with Thymeleaf, HTMX, and Tailwind CSS so no separate frontend build is required. It provides six pages:
- **Overview (`/admin`):** Summary counts, registered agents, recent audit rows, hash-chain status, and limit breach alerts.
- **Approvals (`/admin/approvals`):** Approve, Reject, or Edit & Approve pending high-risk requests.
- **Tool Registry (`/admin/tools`):** Register tools, change risk levels, toggle active state, or import OpenAPI specs.
- **Policies & Playground (`/admin/policies`):** Manage versioned rules and dry-run test calls.
- **Kill Switch (`/admin/killswitch`):** Instant circuit-cut controls for agents, tools, or all writes.
- **Audit Explorer (`/admin/audit`):** Filter logs (including UTC date range), verify the SHA-256 chain, and export CSV/JSON.

For deployment, the project runs locally with H2 (`--spring.profiles.active=h2`) or PostgreSQL, includes a multi-stage `Dockerfile` and `render.yaml`, and is deployed live at https://agentgate-o6ja.onrender.com/admin.

---

## 9. Limitations and Honest Implementation Notes

1. **Dynamic MCP Client Calls:** `spring-ai-starter-mcp-client` is declared in `pom.xml`, while `McpDownstreamAdapter` sends HTTP JSON-RPC `tools/call` via `RestClient` (`spring.ai.mcp.client.enabled=false`) so admins can register new downstream MCP tools at runtime without restarting Spring Boot.
2. **Filter vs. Guard Authorization:** `AgentGateAuthorizationManager` checks JWT validity and whether the `AgentProfile` is enabled at the HTTP filter level, while argument-level rules (like `amount <= 2000`) run in `PolicyEvaluationGuard` after the JSON-RPC body is parsed.
3. **Tracing:** Each call creates and propagates a `traceId` (`X-Trace-Id` header and saved in `audit_records`) alongside Micrometer metrics (`/actuator/prometheus`), without an external Jaeger or Zipkin server.

---

## 10. Conclusion

AgentGate satisfies all CSE 444 functional requirements (`FR1–FR10`), quality targets (`QA1–QA5`), and required design patterns. By separating security filters, pluggable pre/post guards, fail-safe policy caching, human approval state transitions, and tamper-evident audit logging, the gateway keeps AI agent tool calls safe while letting developers onboard new REST APIs in minutes.
