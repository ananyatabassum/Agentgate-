# CSE 444: Software Architecture and Design Patterns
## Project Report: AgentGate (Governance Gateway for AI Agents' Tool Calls)

- **Name:** Ananya Tabassum
- **GitHub Link:** https://github.com/ananyatabassum/Agentgate-
- **Live Project:** https://agentgate-o6ja.onrender.com/admin
- **Date:** December 2026

## 1. Problem Statement and Goal

When a company connects an AI chatbot to internal APIs using the Model Context Protocol (MCP), the bot can check orders, send messages, or issue refunds by calling tools. If every team connects its bots straight to those servers, there is no central place checking who is calling what or stopping dangerous requests.

Without a gateway in the middle, a prompt injection can trick a support bot into issuing a large refund, sensitive user fields such as phone numbers or National IDs can leak to the AI model, and security teams have no reliable log of what happened. At the same time, developers will skip using the gateway if adding a new REST API takes too much setup time.

AgentGate sits as a single front door between AI agents and downstream MCP or REST tools. Every call is authenticated, checked against schema and rate limits, evaluated by default-deny rules, held for human approval when risky, cleaned of sensitive fields, and saved in a hash-chained audit log.

## 2. Technology Stack

| Layer | Technology | Role in Project |
| :--- | :--- | :--- |
| Language & Threads | Java 21 (Virtual Threads) | Handles concurrent calls cleanly with normal blocking code |
| Framework | Spring Boot 3.4.5 (Spring MVC) | REST endpoints, MCP server, scheduling, dependency injection |
| MCP Integration | Spring AI MCP (1.0.0) | Exposes `/mcp/sse` and `/mcp/message` for agents |
| Security | Spring Security OAuth2 | Issues and checks `client_credentials` JWT tokens |
| Resilience & Cache | Resilience4j (2.3.0), Caffeine | Circuit breakers, timeouts, and policy caching |
| Validation & Import | NetworkNT JSON Schema (1.5.6), Swagger Parser (2.1.25) | Validates arguments and imports OpenAPI 3.x files |
| Database | Spring Data JPA (PostgreSQL, H2) | Stores tools, agents, policies, approvals, kill switches, audits |
| Web Console | Thymeleaf, HTMX, Tailwind CSS | Admin UI for approvals, tools, policies, and audit logs |
| Metrics | Micrometer & Actuator | Tracks call counts, latency, and `/actuator/prometheus` |

## 3. System Architecture

### 3.1 How a Tool Call Works

1. **Login (`POST /oauth2/token`):** Each agent authenticates with its client ID and secret using OAuth2 `client_credentials` and gets a signed JWT. It can also attach an end-user ID through a JWT claim or the `X-End-User-Id` header.
2. **Tool List (`tools/list` on `POST /mcp/message`):** `ToolVisibilityService` filters out disabled tools, kill-switched tools, tools whose circuit breaker is `OPEN`, and tools the agent is not allowed to call.
3. **Pre-Call Guards (`GovernedToolProxy`):** When an agent runs `tools/call`, six ordered guards check the request before any external API is touched: `KillSwitchGuard` (10), `SchemaValidationGuard` (20), `RateLimitAndQuotaGuard` (30), `BlastRadiusGuard` (40), `PolicyEvaluationGuard` (50), and `HumanApprovalGuard` (60).
4. **Downstream Call (`ToolCallExecutor`):** If allowed, `ToolCallExecutor` runs either `RestOpenApiAdapter` or `McpDownstreamAdapter` wrapped in Resilience4j `CircuitBreaker` and `TimeLimiter`.
5. **Post-Call Cleanup:** `PiiRedactionGuard` masks emails, Bangladeshi phone numbers, and 10/13/17-digit NIDs based on the agent's clearance level. `PayloadTruncationGuard` cuts responses larger than 16 KB and adds a truncation notice.
6. **Audit Record (`AuditTrailService`):** Every call (allowed, denied, dry-run, or held) publishes `ToolCallCompletedEvent` and writes a row into `audit_records` with a SHA-256 hash chained to the previous row.

### 3.2 Spring Security Filter Chains

`SecurityConfig` splits traffic into four ordered `SecurityFilterChain` beans so API calls and browser logins do not conflict:
- Order 1 (`/oauth2/**`, `/.well-known/**`): OAuth2 Authorization Server token endpoints.
- Order 2 (`/mcp/**`): Stateless JWT Resource Server with `AgentGateAuthorizationManager`, which blocks tokens from disabled agents immediately.
- Order 3 (`/api/admin/**`): Admin REST APIs protected by `ROLE_ADMIN` (HTTP Basic or session), with CSRF disabled for API requests.
- Order 4 (`/admin/**`, `/login`): Thymeleaf Admin Console using form login and CSRF protection.

## 4. Design Patterns Used

| Pattern | Main Classes | How It Works |
| :--- | :--- | :--- |
| Proxy | `GovernedToolProxy` | Single entry point for all tool calls so agents never connect directly to downstream servers. |
| Chain of Responsibility | `GuardChain`, `PreCallGuard`, `PostCallGuard` | Runs ordered Spring guard beans. Adding a new check only needs a new `@Component` bean. |
| Strategy | `PolicyConditionEvaluator`, `RedactionStrategy`, `DownstreamToolAdapter` | Supports pluggable rule operators (`EQ`, `LTE`, `REGEX`, `EQUALS_END_USER`), PII redactors, and adapters. |
| Adapter | `RestOpenApiAdapter`, `McpDownstreamAdapter` | Puts REST endpoints and downstream MCP servers behind one `DownstreamToolAdapter` interface. |
| State | `ApprovalState` and 6 state classes | Controls valid transitions on `ApprovalRequest` (`PENDING` to `APPROVED`, `EDITED_AND_APPROVED`, `REJECTED`, `TIMED_OUT`, or `CANCELLED_BY_KILLSWITCH`). |
| Command | `ToolCallCommand`, `ToolCallExecutor` | Keeps call arguments, identity, and policy info in one object so approved calls can be edited and executed later. |
| Observer | `ApplicationEvent` and `@TransactionalEventListener` | Handles audit logging, approval webhooks, kill-switch cancellations, breach alerts, and cache eviction. |
| Decorator | `ToolResilienceDecorator`, `FailSafeCachingPolicyRepository` | Wraps adapters with Resilience4j circuit breakers/timeouts, and wraps `DatabasePolicyStore` with Caffeine fail-safe caching. |

## 5. Key Architecture Decisions (ADRs)

Six Architecture Decision Records are included in `docs/adr/`:
1. ADR-001 (Spring MVC + Java 21 Virtual Threads vs. WebFlux): Chosen because guard chains, JPA calls, and OAuth2 Authorization Server work naturally with imperative code, while virtual threads handle high concurrency.
2. ADR-002 (Default-Deny Policy, 10s Reload & 5-Min Fail-Safe): Rules resolve as `DENY > REQUIRE_APPROVAL > ALLOW > DEFAULT_DENY`. A 5-second Caffeine cache plus event invalidation gives sub-10s updates. During a DB outage, `MEDIUM`/`HIGH` tools fail closed immediately while `LOW` tools use cached rules for up to 5 minutes.
3. ADR-003 (Explicit State Pattern vs. Spring Statemachine): Keeps the 6 approval states simple and easy to unit test without heavy configuration.
4. ADR-004 (Hash-Chained Audit Trail): Uses a `ReentrantLock` around a `REQUIRES_NEW` transaction and a sorted-key Jackson `ObjectMapper` so concurrent threads never break the SHA-256 chain.
5. ADR-005 & ADR-006 (Pluggable Guards & Extension Seams): New guards, condition operators, redactors, or adapters can be added as new beans without rewriting existing pipeline code.

## 6. Functional Requirements (FR1 to FR10)

| ID | Requirement | Implementation |
| :--- | :--- | :--- |
| FR1 | Tool Registry | `RegisteredTool` supports MCP and REST tools (risk level, operation type, owning team, JSON Schema). `OpenApiImporterService` imports OpenAPI 3.x YAML/JSON files without code edits. |
| FR2 | Agent Identity | OAuth2 `client_credentials` per agent (`support-bot-1`, `finance-bot-1`) plus end-user delegation via JWT claim or `X-End-User-Id` header. |
| FR3 | Policies | Versioned rules, default `DENY`, BDT limits (`amount <= 2000`), ownership checks (`EQUALS_END_USER`), 5s cache hot-reload, and `DRY_RUN` mode (`WOULD_BLOCK`). |
| FR4 | Human Approval | High-risk and `REQUIRE_APPROVAL` calls pause in `PENDING`. Web queue and async webhook notify reviewers to Approve, Reject, or Edit args (schema re-validated). Scheduled sweeper auto-expires old requests. |
| FR5 | Guards | JSON Schema validation pre-call. Clearance-based PII redaction (email, BD phone `+8801...`/`01[3-9]...`, 10/13/17-digit BD NID) and 16 KB truncation post-call. |
| FR6 | Limits & Alerts | Per-minute rate limits, daily quotas, and hourly `WRITE` blast-radius cap (20/hour). Breaches block calls, save `LimitBreachAlert`, increment Micrometer counters, and appear on `/admin`. |
| FR7 | Audit Trail | Logs agent, user, tool, redacted args, deciding rule, approval info, latency, outcome, and SHA-256 chain hash. Searchable (including date range), CSV/JSON exportable, and verifiable via UI or `--verify-audit`. |
| FR8 | Kill Switch | Instantly disables an `AGENT`, a `TOOL`, or `ALL_WRITE` tools and cancels matching `PENDING` approvals. |
| FR9 | Policy Playground | `/admin/policies` and `POST /api/admin/playground/evaluate` test real or draft YAML/JSON rules with no side effects and show the guard trace. |
| FR10 | Downstream Health | Per-tool Resilience4j timeouts and circuit breakers. Tools in `OPEN` or `FORCED_OPEN` state are hidden from `tools/list` until recovery. |

## 7. Testing and Quality Attribute Results (QA1 to QA5)

All 12 automated tests (`./mvnw test`) passed with 0 failures and 0 errors:

| Quality Target | Test Class | Result |
| :--- | :--- | :--- |
| QA1 Security | `SecurityRedTeamTest` | 30/30 malicious calls (refunds > 2,000 BDT, cross-customer reads, bad JSON types, injection payloads, disabled tokens, high-risk calls) were blocked or held; <= 5% false positives across 200 valid calls. |
| QA2 Performance | `GatewayOverheadBenchmarkTest` | 250 calls finished in 1,368 ms (182.7 calls/sec) with p95 = 15 ms (target is <= 30 ms at >= 100 RPS). |
| QA3 Auditability | `AuditTamperVerificationTest`, `Milestone5AuditTest` | Search query ran in under 1 second. Direct SQL `UPDATE` on `audit_records` was caught by `HashChainVerifier.verify()` with the exact tampered row ID. CLI `--verify-audit` printed `AUDIT_VERIFY_OK`. |
| QA4 Fail-Safe | `PolicyStoreFailSafeTest` | When primary policy store throws a DB error, `MEDIUM`/`HIGH` tools deny immediately while `LOW` tools work on cached policies up to 5 minutes (+4m59s passes, +5m01s denies). |
| QA5 Adoption | `OpenApiOnboardingIntegrationTest`, `docs/onboarding-guide.md` | Imported an OpenAPI spec, set risk level to `MEDIUM`, added an `ALLOW` policy, got an OAuth2 token, and called the tool over MCP with zero Java changes. |

## 8. Admin Console and Deployment

The Admin Console (`/admin/**`) is built with Thymeleaf, HTMX, and Tailwind CSS and includes six pages: Overview (`/admin`), Approvals (`/admin/approvals`), Tool Registry (`/admin/tools`), Policies & Playground (`/admin/policies`), Kill Switch (`/admin/killswitch`), and Audit Explorer (`/admin/audit`).

AgentGate runs locally with H2 (`--spring.profiles.active=h2`) or PostgreSQL, packages with a `Dockerfile` and `render.yaml`, and is deployed live at https://agentgate-o6ja.onrender.com/admin.

## 9. Notes and Limitations

1. Dynamic MCP Calls: `spring-ai-starter-mcp-client` is in `pom.xml`, while `McpDownstreamAdapter` sends HTTP JSON-RPC `tools/call` via `RestClient` so admins can register new downstream MCP tools at runtime without restarting the app.
2. Filter vs. Guard Checks: `AgentGateAuthorizationManager` checks JWT validity and whether the agent is enabled at the HTTP filter level, while argument-level rules (like `amount <= 2000`) run in `PolicyEvaluationGuard` after parsing the JSON-RPC body.
3. Tracing: Each request creates and passes a `traceId` (`X-Trace-Id` header and saved in `audit_records`) alongside Micrometer metrics (`/actuator/prometheus`), without an external Jaeger or Zipkin server.

## 10. Conclusion

AgentGate meets all CSE 444 functional requirements (FR1 to FR10), quality targets (QA1 to QA5), and design pattern goals. Separating security filters, pluggable guards, fail-safe caching, human approval states, and hash-chained audit logging keeps agent tool calls controlled while letting developers add new REST tools in a few minutes.
