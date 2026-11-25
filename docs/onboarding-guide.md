# AgentGate Zero-Code REST Tool Onboarding Guide (< 10 Minutes)

This guide walks a developer through onboarding any existing REST API into **AgentGate** with **zero Java code changes**, configuring its risk level and access policy, and invoking it through the unified MCP gateway endpoint.

## Prerequisites
- AgentGate running (`./mvnw spring-boot:run -Dspring-boot.run.profiles=h2` or PostgreSQL default profile).
- Admin credentials (default: `admin` / `admin123`).
- An OpenAPI 3.x JSON or YAML specification for your REST service.

---

## Step 1: Register or Select an Agent Identity (1 Minute)
Create an OAuth2 `client_credentials` agent profile via the Admin API:

```bash
curl -u admin:admin123 -X POST http://localhost:8080/api/admin/agents \
  -H "Content-Type: application/json" \
  -d '{
    "agentId": "billing-agent",
    "displayName": "Billing Assistant",
    "clientSecret": "billing-secret",
    "clearanceLevel": "STANDARD",
    "rateLimitPerMinute": 60,
    "dailyQuota": 1000,
    "writeBlastRadiusPerHour": 20,
    "enabled": true
  }'
```

---

## Step 2: Import Your OpenAPI 3.x Spec (2 Minutes)
Either paste your YAML/JSON in the Admin Console at `http://localhost:8080/admin/tools` or call `/api/admin/tools/import-openapi`:

```bash
curl -u admin:admin123 -X POST http://localhost:8080/api/admin/tools/import-openapi \
  -H "Content-Type: application/json" \
  -d '{
    "specContent": "openapi: 3.0.1\ninfo:\n  title: Billing API\n  version: \"1.0\"\nservers:\n  - url: http://localhost:9000\npaths:\n  /invoices/{invoiceId}/credit:\n    post:\n      operationId: apply_invoice_credit\n      summary: Apply credit to an invoice\n      parameters:\n        - name: invoiceId\n          in: path\n          required: true\n          schema:\n            type: string\n      requestBody:\n        required: true\n        content:\n          application/json:\n            schema:\n              type: object\n              required: [amount]\n              properties:\n                amount:\n                  type: number\n                  minimum: 1",
    "defaultRiskLevel": "MEDIUM",
    "owningTeam": "billing"
  }'
```

AgentGate automatically creates the `RegisteredTool` entry (`apply_invoice_credit`), builds its JSON Schema from path/query/body parameters, and wires it to `RestOpenApiAdapter`.

---

## Step 3: Set Risk Level & Add an ALLOW Policy (2 Minutes)
Optionally adjust risk level (`LOW`, `MEDIUM`, `HIGH`):

```bash
curl -u admin:admin123 -X POST http://localhost:8080/api/admin/tools/apply_invoice_credit/risk \
  -H "Content-Type: application/json" \
  -d '{"riskLevel": "MEDIUM"}'
```

Remember AgentGate is **Default-Deny**. Add an `ALLOW` policy rule (which hot-reloads in <= 10 seconds without restart):

```bash
curl -u admin:admin123 -X POST http://localhost:8080/api/admin/policies \
  -H "Content-Type: application/json" \
  -d '{
    "ruleId": "RULE-BILLING-CREDIT-2000",
    "priority": 100,
    "effect": "ALLOW",
    "mode": "ENFORCED",
    "agentId": "billing-agent",
    "toolName": "apply_invoice_credit",
    "conditions": [
      { "field": "amount", "operator": "LTE", "value": 2000 }
    ],
    "description": "Allow invoice credits up to 2000 BDT",
    "active": true
  }'
```

You can verify the rule safely in the **Policy Playground** at `http://localhost:8080/admin/policies` or `POST /api/admin/playground/evaluate` before any real call runs.

---

## Step 4: Obtain an OAuth2 Token & Invoke via Unified MCP Endpoint (2 Minutes)
1. Mint a JWT access token:

```bash
TOKEN=$(curl -s -u billing-agent:billing-secret -X POST http://localhost:8080/oauth2/token \
  -d "grant_type=client_credentials&scope=mcp:tools" | jq -r .access_token)
```

2. Verify the tool appears dynamically in `tools/list`:

```bash
curl -s -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -X POST http://localhost:8080/mcp/message \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

3. Invoke the tool through `GovernedToolProxy`:

```bash
curl -s -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -X POST http://localhost:8080/mcp/message \
  -d '{
    "jsonrpc": "2.0",
    "id": 2,
    "method": "tools/call",
    "params": {
      "name": "apply_invoice_credit",
      "arguments": { "invoiceId": "INV-42", "amount": 500 }
    }
  }'
```

Total elapsed time: **under 10 minutes** with zero Java edits, full schema validation, policy governance, rate limiting, circuit-breaker health hiding, and SHA-256 hash-chained audit logging.
