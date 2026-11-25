# ERROR.md — Known Pitfalls & Self-Correction Log

## Rules for Using This File
1. **Before writing integration code**, scan Section 1 to avoid known Spring Boot 3.4 / Spring AI MCP / Spring Security traps.
2. **Whenever a build failure, test failure, or runtime exception occurs**, log it in Section 2 using the format: `[Date/Milestone] Symptom -> Root Cause -> Applied Fix -> Prevention Rule` so the same error is never repeated.

---

## 1. Pre-Loaded Architectural & Dependency Guardrails

### Guardrail 1: Spring AI MCP Server & Client Starter Dependency Resolution
- **Trap:** Spring AI milestone/release repositories and artifact names shifted between `0.8.x`, `1.0.0-M6`, and `1.0.0`. Using wrong coordinates causes Maven resolution failure.
- **Rule:** Configure Spring Milestone/Snapshot repositories if needed, or pin Spring AI BOM `1.0.0` (`org.springframework.ai:spring-ai-bom:1.0.0`) with `spring-ai-starter-mcp-server-webmvc` and `spring-ai-starter-mcp-client`. Verify `./mvnw dependency:resolve` immediately in Milestone 1 before writing business logic.

### Guardrail 2: Dual Spring Security Filter Chains (OAuth2 Auth Server vs. Resource Server vs. Admin UI)
- **Trap:** Putting OAuth2 Authorization Server (`/oauth2/token`), MCP JWT Resource Server (`/mcp/**`), and Admin Console (`/admin/**`, `/api/admin/**`) into a single `SecurityFilterChain` causes 401/403 redirect loops or CSRF blocks on `POST /mcp/message`.
- **Rule:** Define three distinct `@Order`-annotated `SecurityFilterChain` beans:
  1. `@Order(1)` Authorization Server chain (`OAuth2AuthorizationServerConfiguration.applyDefaultSecurity(http)`).
  2. `@Order(2)` Gateway MCP & API Resource Server chain (`securityMatcher("/mcp/**", "/api/**")`, stateless JWT `oauth2ResourceServer`, CSRF disabled).
  3. `@Order(3)` Admin Web UI chain (`securityMatcher("/admin/**", "/login", "/css/**")`, form/basic admin auth).

### Guardrail 3: Java 21 Virtual Thread Pinning with `synchronized`
- **Trap:** Using `synchronized` blocks around network I/O (downstream REST/MCP calls or webhook dispatches) pins carrier threads and degrades p95 latency under 100 RPS load (violating QA2 <= 30 ms).
- **Rule:** Never use `synchronized` around I/O. Use `java.util.concurrent.locks.ReentrantLock` exclusively for short in-memory operations (such as `AuditRecord` hash-chain sequencing).

### Guardrail 4: Canonical JSON Serialization Breaking Hash-Chain Verification
- **Trap:** PostgreSQL `JSONB` or `HashMap` iteration reorders JSON keys on read, causing `SHA-256` hash recomputation during `audit/verify` to fail on valid rows.
- **Rule:** Always serialize arguments using a dedicated `ObjectMapper` configured with `SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS` and `MapperFeature.SORT_PROPERTIES_ALPHABETICALLY` *before* saving `redactedArgsJson` as a `TEXT` column, and hash that exact persisted string.

### Guardrail 5: Resilience4j Circuit Breaker Hiding Tools Dynamically (FR10)
- **Trap:** Spring AI's `ToolCallbackProvider` caches tool definitions at startup by default, so tripped circuit breakers do not hide downed tools from `tools/list`.
- **Rule:** Implement a dynamic `ToolCallbackProvider` (or MCP `tools/list` handler) that queries `CircuitBreakerRegistry` at request time and filters out any tool whose circuit breaker state is `OPEN` or `FORCED_OPEN`.

### Guardrail 6: `@TransactionalEventListener` After-Commit Persistence Trap
- **Trap:** A `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` method cannot write to the database unless annotated with `@Transactional(propagation = Propagation.REQUIRES_NEW)`. Without `REQUIRES_NEW`, Spring silently drops the audit insert!
- **Rule:** Annotate the audit event listener with both `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` and `@Transactional(propagation = Propagation.REQUIRES_NEW)` (and handle rejected/denied calls that throw security exceptions via a fallback or non-rollback event path so denied calls are ALWAYS audited).

---

## 2. Runtime Error & Resolution Log
*(Agent: Append entries here whenever a compile, test, or runtime error is encountered and resolved.)*

- **Entry Template:**
  - **Context:** `[Milestone X - Component]`
  - **Symptom:** `<exact exception or test failure>`
  - **Root Cause:** `<why it happened>`
  - **Fix & Prevention:** `<what changed>`

- **[2026-11-25 / Milestone 2 - McpStatelessJsonRpcController]:**
  - **Symptom:** `POST /mcp/message` without `sessionId` returned HTTP 400 `"Session ID missing in message endpoint"`.
  - **Root Cause:** Spring AI's `mvcMcpRouterFunction` (`WebMvcSseServerTransportProvider`) runs in `RouterFunctionMapping` (order -1) ahead of `@RestController` `RequestMappingHandlerMapping` (order 0) and unconditionally intercepts all `POST /mcp/message` calls.
  - **Fix & Prevention:** Added `McpRouterConfig` `BeanPostProcessor` wrapping `mvcMcpRouterFunction` so `POST /mcp/message` without `?sessionId=` returns `Optional.empty()` and falls through to `McpStatelessJsonRpcController`, while SSE sessions with `?sessionId=` still route to `WebMvcSseServerTransportProvider`.

- **[2026-11-25 / Milestone 6 - Test Isolation Across Shared H2 Context]:**
  - **Symptom:** `Milestone6AdminUiTest` failed on `/admin/audit/verify` expecting `"Audit chain verified"` after `Milestone5AuditTest` ran an intentional SQL `UPDATE` tamper test.
  - **Root Cause:** Spring TestContext caching shares the `jdbc:h2:mem:agentgate_test` database across test classes using the same context configuration.
  - **Fix & Prevention:** Restored the tampered row's original fields in a `finally` block in `Milestone5AuditTest` and `AuditTamperVerificationTest`.