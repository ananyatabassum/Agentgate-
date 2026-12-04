# CSE 444: Software Architecture and Design Patterns — Project Report

## Project 1: AgentGate — Governance Gateway for AI Agents' Tool Calls

- **Student / Repository Owner:** `ananyatabassum`
- **Source Repository:** https://github.com/ananyatabassum/Agentgate-
- **Live Deployment:** https://agentgate-o6ja.onrender.com/admin
- **Technology Baseline:** Java 21 (Virtual Threads), Spring Boot 3.4.5, Spring AI MCP 1.0.0, Spring Security OAuth2, Resilience4j 2.3.0, Caffeine, Spring Data JPA (PostgreSQL / H2), Thymeleaf + HTMX

---

## 1. Executive Summary & Problem Statement

Autonomous AI agents increasingly interact with enterprise business systems using the **Model Context Protocol (MCP)** to look up orders, issue refunds, or initiate financial transfers. When teams connect agents directly to downstream tool servers without centralized governance, three critical risks block production adoption:

1. **Prompt Injection & Unauthorized Actions:** A compromised or misled agent can be tricked into calling high-impact operations (e.g., issuing refunds above policy thresholds or reading another customer's records).
2. **Data Leakage & Unbounded Blast Radius:** Unfiltered tool responses can expose sensitive PII (emails, phone numbers, National IDs), while runaway agent loops can flood downstream services with mutating requests.
3. **Lack of Auditability & Developer Friction:** Security teams lack a tamper-evident record of *who* called *what* on *whose behalf*, while heavyweight custom wrappers slow down onboarding new REST tools.

**AgentGate** solves this by acting as the single governed front door between AI agents and downstream MCP or REST tools. Every call passes through OAuth2 authentication, an ordered pluggable Guard Chain, a versioned default-deny Policy Engine with human-in-the-loop approvals, Resilience4j circuit breakers, PII redaction, and a concurrency-safe SHA-256 hash-chained audit ledger.

---

## 2. System Architecture & Request Pipeline

AgentGate uses **Spring MVC with Java 21 Virtual Threads** (`spring.threads.virtual.enabled=true`) rather than reactive WebFlux, preserving straightforward imperative guard pipelines and synchronous JPA/JDBC transaction semantics (see [ADR-001](adr/ADR-001.md)).

### 2.1 High-Level Component Architecture

```mermaid
flowchart TD
    Agent["AI Agent (MCP Client + OAuth2 JWT)"] -->|"POST /oauth2/token"| AuthServer["OAuth2 Authorization Server"]
    Agent -->|"POST /mcp/message or GET /mcp/sse"| SecFilter["AgentGateAuthorizationManager (Enabled Agent Check)"]
    SecFilter -->|"tools/list"| Visibility["ToolVisibilityService (Policy + KillSwitch + CircuitBreaker Filter)"]
    SecFilter -->|"tools/call"| Proxy["GovernedToolProxy (Proxy Pattern)"]

    Proxy --> PreGuards["Pre-Call GuardChain (Chain of Responsibility)"]
    PreGuards --> G1["10: KillSwitchGuard"]
    G1 --> G2["20: SchemaValidationGuard (JSON Schema)"]
    G2 --> G3["30: RateLimitAndQuotaGuard"]
    G3 --> G4["40: BlastRadiusGuard (WRITE Cap)"]
    G4 --> G5["50: PolicyEvaluationGuard (Default-Deny Engine)"]
    G5 --> G6["60: HumanApprovalGuard (State Machine)"]

    G6 -->|"Allowed"| Executor["ToolCallExecutor (Command) + ToolResilienceDecorator"]
    Executor -->|"ToolType.REST"| RestAdapter["RestOpenApiAdapter"]
    Executor -->|"ToolType.MCP"| McpAdapter["McpDownstreamAdapter"]

    RestAdapter --> PostGuards["Post-Call GuardChain"]
    McpAdapter --> PostGuards
    PostGuards --> P1["10: PiiRedactionGuard (Email, BD Phone, BD NID)"]
    P1 --> P2["20: PayloadTruncationGuard (16 KB Cap)"]

    Proxy -->|"ToolCallCompletedEvent"| Audit["AuditTrailService (SHA-256 Hash Chain)"]
    G3 -->|"LimitBreachedEvent"| Alerts["LimitBreachAlertService"]
    G6 -->|"ApprovalRequestedEvent"| Webhook["ApprovalWebhookDispatcher + Admin Console"]
```

### 2.2 Multi-Chain Spring Security Isolation

To prevent redirect loops and CSRF conflicts between machine-to-machine MCP calls and browser sessions, `SecurityConfig` configures four `@Order`-annotated `SecurityFilterChain` beans:
1. **`@Order(1)` Authorization Server (`/oauth2/**`, `/.well-known/**`):** Issues OAuth2 `client_credentials` JWTs backed by `JpaAgentRegisteredClientRepository` (`AgentProfile`), embedding `agent_id` and `clearance` claims.
2. **`@Order(2)` MCP Resource Server (`/mcp/**`):** Stateless JWT validation paired with `AgentGateAuthorizationManager`, which immediately rejects tokens belonging to disabled agents.
3. **`@Order(3)` Admin REST APIs (`/api/admin/**`):** Requires `ROLE_ADMIN` via HTTP Basic or Admin session with CSRF disabled for programmatic onboarding and automation.
4. **`@Order(4)` Admin Web Console (`/admin/**`, `/login`):** Form-based login with CSRF protection (propagated automatically in HTMX via `<meta name="_csrf">`).

---

## 3. Design Patterns Applied

Every pattern below is explicitly implemented in the codebase and documented in `docs/adr/`:

| Pattern | Implementation Classes | Role in AgentGate |
| :--- | :--- | :--- |
| **Proxy** | `GovernedToolProxy` | Single front door enforcing pre-call guards, downstream execution, post-call sanitization, metrics, and audit emission. |
| **Chain of Responsibility** | `GuardChain`, `PreCallGuard`, `PostCallGuard` | Ordered Spring `@Order` beans; adding a new guard requires adding a single `@Component` without editing `GuardChain` or `GovernedToolProxy`. |
| **Strategy** | `PolicyConditionEvaluator`, `RedactionStrategy`, `DownstreamToolAdapter` | Pluggable rule predicates (`EQ`, `NEQ`, `LT`, `LTE`, `GT`, `GTE`, `IN`, `REGEX`, `EQUALS_END_USER`), clearance-based PII redactors, and protocol adapters. |
| **Adapter** | `RestOpenApiAdapter`, `McpDownstreamAdapter` | Normalizes OpenAPI REST endpoints and downstream MCP JSON-RPC servers behind one `DownstreamToolAdapter` contract. |
| **State** | `ApprovalState`, `PendingState`, `ApprovedState`, `EditedAndApprovedState`, `RejectedState`, `TimedOutState`, `CancelledByKillSwitchState` | Enforces valid transitions on `ApprovalRequest`, throws `IllegalApprovalTransitionException` on invalid transitions, and supports schema-validated argument editing. |
| **Command** | `ToolCallCommand`, `ToolCallExecutor` | Encapsulates `callId`, `traceId`, `agentId`, `endUserId`, `originalArgs`, `effectiveArgs`, and policy metadata for deterministic execution after approval. |
| **Observer** | `ApplicationEvent` + `@TransactionalEventListener` / `@EventListener` | Decouples `ToolCallCompletedEvent` (audit writer), `ApprovalRequestedEvent` (webhook dispatcher), `KillSwitchActivatedEvent` (cascade cancellation), `LimitBreachedEvent` (alert persistence), `PolicyChangedEvent` (cache eviction), and `ToolHealthChangedEvent` (MCP tool list sync). |
| **Decorator** | `ToolResilienceDecorator`, `FailSafeCachingPolicyRepository` | Wraps downstream adapter execution with Resilience4j `CircuitBreaker` + `TimeLimiter`, and decorates `DatabasePolicyStore` with a 5s hot-reload Caffeine cache and 5-minute fail-safe snapshot. |

### 3.1 Human Approval State Machine

```mermaid
stateDiagram-v2
    [*] --> PENDING: "HIGH risk or REQUIRE_APPROVAL"
    PENDING --> APPROVED: "approve()"
    PENDING --> EDITED_AND_APPROVED: "editAndApprove() + JSON Schema re-valid"
    PENDING --> REJECTED: "reject()"
    PENDING --> TIMED_OUT: "sweepExpiredApprovals()"
    PENDING --> CANCELLED_BY_KILLSWITCH: "KillSwitchActivatedEvent"
    APPROVED --> [*]
    EDITED_AND_APPROVED --> [*]
    REJECTED --> [*]
    TIMED_OUT --> [*]
    CANCELLED_BY_KILLSWITCH --> [*]
```

---

## 4. Architecture Decision Records (ADRs)

All six architectural decisions are recorded in `docs/adr/`:
- **ADR-001:** *Spring MVC + Java 21 Virtual Threads vs. Spring WebFlux* — chosen for imperative guard readability, JDBC/JPA compatibility, and native `spring-boot-starter-oauth2-authorization-server` support.
- **ADR-002:** *Default-Deny Policy Engine, <=10s Hot-Reload & 5-Minute Fail-Safe Caching* — enforces `DENY > REQUIRE_APPROVAL > ALLOW > DEFAULT_DENY`, 5s Caffeine TTL + event eviction, and risk-tiered DB outage degradation.
- **ADR-003:** *Explicit State Pattern vs. Spring Statemachine* — eliminates heavy state-machine framework overhead while ensuring compile-time transition safety across 6 approval states.
- **ADR-004:** *Concurrency-Safe SHA-256 Hash-Chained Audit Log* — uses a `ReentrantLock` around `PROPAGATION_REQUIRES_NEW` inserts with canonical sorted-key JSON (`TEXT` column) so concurrent virtual threads never fork `prevHash`.
- **ADR-005:** *Plug-and-Play Guard Chain & Adapter/Proxy Architecture* — isolates governance checks, resilience decorators, and downstream protocols.
- **ADR-006:** *Extension Seams for Mid-Project Change Requests* — documents additive extension points (`PreCallGuard`, `PostCallGuard`, `PolicyConditionEvaluator`, `RedactionStrategy`, `DownstreamToolAdapter`, and domain event listeners).

---

## 5. Functional Requirements Compliance (`FR1–FR10`)

| Requirement | Implementation Summary | Key Endpoints / Components |
| :--- | :--- | :--- |
| **FR1** Tool Registry & Unified MCP | Register `MCP` and `REST` tools with `riskLevel`, `operationType`, `owningTeam`, and JSON Schema; import OpenAPI 3.x YAML/JSON specs; expose healthy permitted tools via one MCP endpoint. | `POST /api/admin/tools`, `POST /api/admin/tools/import-openapi`, `POST /mcp/message`, `GET /mcp/sse` |
| **FR2** Agent Identity & Delegation | OAuth2 `client_credentials` authentication (`AgentProfile`) plus optional delegated `end_user_id` JWT claim or `X-End-User-Id` header evaluated in policies. | `POST /oauth2/token`, `AgentIdentityExtractor`, `AgentGateAuthorizationManager` |
| **FR3** Policies | Default `DENY`; BDT thresholds (`LTE`) & customer ownership (`EQUALS_END_USER`); `PolicyVersion` tracking; <= 10s hot-reload; `DRY_RUN` logging `WOULD_BLOCK`. | `POST /api/admin/policies`, `PolicyEngine`, `FailSafeCachingPolicyRepository` |
| **FR4** Human Approval | `PENDING` hold for `HIGH` risk / `REQUIRE_APPROVAL`; web queue + async webhook; approve, reject, or schema-revalidated edit; scheduled auto-timeout (`TIMED_OUT`); agent polling response. | `POST /api/admin/approvals/{id}/approve\|reject\|edit`, `GET /mcp/approvals/{id}` |
| **FR5** Pre/Post Guards | NetworkNT JSON Schema validation pre-call; clearance-based PII redaction (email, BD phone `+8801...`/`01[3-9]...`, 10/13/17-digit BD NID); 16 KB truncation notice post-call. | `SchemaValidationGuard`, `PiiRedactionGuard`, `PayloadTruncationGuard` |
| **FR6** Limits & Alerts | Per-minute token-bucket rate limits and daily quotas per `(agent)` and `(agent, tool)`; rolling 1-hour `WRITE` blast-radius cap (`20/hr` default); persisted `LimitBreachAlert`, UI badge, and Micrometer counter. | `RateLimitAndQuotaGuard`, `BlastRadiusGuard`, `GET /api/admin/alerts` |
| **FR7** Tamper-Evident Audit | Canonical SHA-256 hash chaining (`GENESIS` -> `N`), search filters (`agentId`, `endUserId`, `toolName`, `outcome`, `from`, `to`), CSV/JSON export, UI verifier, and `--verify-audit` CLI. | `GET /api/admin/audit`, `/api/admin/audit/export`, `POST /api/admin/audit/verify`, `--verify-audit` |
| **FR8** Kill Switch | Instant disable by `AGENT`, `TOOL`, or `ALL_WRITE`, automatically cancelling matching `PENDING` approvals via `KillSwitchActivatedEvent`. | `POST /api/admin/kill-switch`, `KillSwitchGuard`, `/admin/killswitch` |
| **FR9** Policy Playground | Dry-run simulator accepting current or draft YAML/JSON rules and returning `{ decision, matchedRuleId, ruleVersion, explanation, guardTrace }` with zero side effects. | `POST /api/admin/playground/evaluate`, `/admin/policies` |
| **FR10** Downstream Health | Per-tool Resilience4j `TimeLimiter` and `CircuitBreaker`; `OPEN` / `FORCED_OPEN` tools are excluded from `tools/list` until transitioning back to `HALF_OPEN` / `CLOSED`. | `ToolResilienceDecorator`, `ToolVisibilityService`, `McpGatewayToolRegistrar` |

---

## 6. Quality Attributes & Verification Evidence (`QA1–QA5`)

The complete automated verification suite (`./mvnw test`, 12 tests across 11 test classes) passed with **0 failures and 0 errors** on commit `7291a12` (subsequent commit `9d70b4c` added only the live deployment link in `README.md`):

| Quality Attribute | Automated Verification Class | Measured Outcome |
| :--- | :--- | :--- |
| **QA1 Security** | `SecurityRedTeamTest` | **30/30 (100%)** scripted malicious calls (BDT refunds > 2,000, cross-customer IDOR, schema smuggling, SQL/path injection strings, disabled agent tokens, high-risk calls) blocked or held for approval; **<= 5%** false positives across **200** legitimate calls. |
| **QA2 Performance** | `GatewayOverheadBenchmarkTest` | Executed **250 calls** in `1,368 ms` (**182.7 RPS** sustained) against a fast downstream mock with **p95 = 15 ms** (target: `<= 30 ms` at `>= 100 RPS`). |
| **QA3 Auditability** | `AuditTamperVerificationTest` & `Milestone5AuditTest` | Multi-filter search completed in **< 1 second**; direct SQL `UPDATE` tampering on `audit_records` was detected by `HashChainVerifier.verify()` with the **exact tampered row ID** flagged. CLI `--verify-audit` returned `AUDIT_VERIFY_OK` (exit code `0`). |
| **QA4 Fail-Safe Availability** | `PolicyStoreFailSafeTest` | Under simulated DB outage (`DataAccessResourceFailureException`), `MEDIUM` and `HIGH` risk tools failed closed (`DENY`) immediately, while `LOW` risk tools continued serving from cached policies at `+4m59s` and failed closed at `+5m01s`. |
| **QA5 Adoption** | `OpenApiOnboardingIntegrationTest` & `docs/onboarding-guide.md` | End-to-end test proved importing an OpenAPI 3.x spec, setting risk level to `MEDIUM`, adding an `ALLOW` policy, minting an OAuth2 JWT, and calling the tool over MCP works with **zero Java code changes**. |

---

## 7. Admin Console, Deployment & Design Trade-offs

### 7.1 Server-Rendered Admin Console (`/admin/**`)
Built with Thymeleaf, HTMX, and Tailwind CSS for zero-build-step operations:
- **Governance Overview (`/admin`):** Live counts of agents, tools, policies, pending approvals, active kill switches, breach alerts, and hash-chain verification status.
- **Human Approvals (`/admin/approvals`):** Approve, Reject, or Edit & Approve JSON arguments inline.
- **Tool Registry (`/admin/tools`):** Register tools, adjust risk levels, toggle enabled state, or paste OpenAPI 3.x YAML/JSON specs.
- **Policies & Playground (`/admin/policies`):** Manage versioned rules and simulate draft YAML/JSON rules safely.
- **Kill Switch (`/admin/killswitch`):** Instant `AGENT`, `TOOL`, and `ALL_WRITE` circuit-cut controls.
- **Audit Explorer (`/admin/audit`):** Searchable ledger with UTC time-range filters, CSV/JSON export, and one-click SHA-256 verification.

### 7.2 Known Design Trade-offs & Scope Notes
- **Runtime MCP Client Transport:** `spring-ai-starter-mcp-client` is included in `pom.xml`, while `McpDownstreamAdapter` invokes dynamically registered MCP servers over `RestClient` HTTP JSON-RPC (`spring.ai.mcp.client.enabled=false`) so downstream MCP tools can be added via the UI/API without application restarts.
- **Filter-Layer vs. Guard-Layer Authorization:** `AgentGateAuthorizationManager` enforces JWT authentication and enabled-agent revocation at the HTTP filter layer (`/mcp/**`), whereas JSON-RPC argument-level policy rules are evaluated inside `PolicyEvaluationGuard` once request payloads are parsed.
- **Observability:** Each request generates and propagates a `traceId` (`X-Trace-Id` header and persisted `AuditRecord.traceId`) alongside Micrometer counters/timers exposed at `/actuator/prometheus`, without requiring an external Jaeger/Zipkin tracing backend.

---

## 8. Conclusion
AgentGate delivers a complete, production-structured governance gateway for AI agent tool calls in Spring Boot 3.4 / Java 21. Every functional requirement (`FR1–FR10`), architectural pattern, ADR justification, and measurable quality attribute (`QA1–QA5`) is backed by working code, automated verification tests, and a live cloud deployment.
