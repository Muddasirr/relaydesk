# relaydesk

**A real-time customer support desk API in Spring Boot.** Customers open tickets and chat live. Claude triages every ticket and drafts a first reply. Agents work a live queue, and RabbitMQ timers escalate any ticket that misses its SLA.

Java 21 · Spring Boot 3.5 · WebSockets (STOMP) · RabbitMQ · PostgreSQL · Redis · OAuth2 / OpenID Connect (Keycloak) · Anthropic Claude API · Micrometer + Prometheus · OpenTelemetry · Testcontainers · Docker · Helm

```mermaid
flowchart LR
  CU[Customer app] -- "JWT (REST + STOMP)" --> APP[Spring Boot]
  AG[Agent console] -- "OIDC session (Keycloak)" --> APP
  APP --> PG[(PostgreSQL<br/>full-text search)]
  APP -- "stats cache" --> R[(Redis)]
  APP -- after commit --> X{{RabbitMQ<br/>exchange: desk}}
  X --> TQ[desk.triage] --> TW[Triage worker] -- structured output --> CL[Claude]
  TQ -. retries exhausted .-> DLQ[desk.triage.dlq]
  X --> W[desk.sla.wait.&lt;priority&gt;<br/>TTL queues] -. expired .-> SC[desk.sla.check] --> SW[SLA worker]
  APP <-- "STOMP broker relay" --> RS[RabbitMQ STOMP] <-- WebSocket fan-out --> CU & AG
```

## What's interesting in here

**Real-time across replicas.** Clients speak STOMP over WebSocket. With `RELAYDESK_WS_RELAY=true`, Spring relays to RabbitMQ's STOMP plugin instead of an in-memory broker, so a reply saved on pod A reaches a customer connected to pod B. The test suite runs through the relay.
- Every frame is authorized in a `ChannelInterceptor`. Customers authenticate the CONNECT frame with a JWT; agents arrive with their OIDC session from the handshake.
- A customer can subscribe only to their own ticket's topic. The live queue and the `.internal` notes topic are agents-only. Client `SEND` is rejected, because all writes go through the validated REST API.
- An origin allow-list blocks cross-site WebSocket hijacking of agents' session cookies.

**SLA timers without a scheduler or plugin.** Each new or re-prioritised ticket publishes a timer message to `desk.sla.wait.<priority>`. That queue's TTL equals the SLA, and expired messages dead-letter into `desk.sla.check`.
- There's **one wait queue per priority** because RabbitMQ only expires messages at the head of a queue. With mixed TTLs in one queue, a 24-hour timer would hold back a 15-minute one behind it.
- Timers are **never cancelled**. Each carries the due date it was scheduled for, and the worker ignores it if the ticket's due date has since moved or an agent already replied.
- Breached tickets are flagged, escalated one priority step and pushed to every agent's screen.

**AI triage that's safe to run unattended** (`ClaudeTriager`):
- **Structured outputs** via the Anthropic Java SDK: the reply is constrained to a JSON schema derived from a Java record (`category`, `priority`, `summary`, `suggestedReply`), so there's no string parsing.
- **Prompt-injection hygiene**: ticket text is wrapped in tags, closing tags inside it are neutralised, and the system prompt says it's data, not instructions. The suggested reply is only a draft an agent edits. Nothing the model writes reaches a customer automatically, and customers never see AI fields.
- **Failure handling**:
  - Rate limits, overload, 5xx and network errors are transient: the listener retries with exponential backoff, then the message lands in `desk.triage.dlq`.
  - A refusal or unusable output falls back to deterministic rules, so tickets still get routed.
  - With no API key, the rules are used directly and the whole stack runs offline.
- **The model call holds no DB connection**: the worker reads the ticket, calls Claude outside any transaction, then writes the result in a short transaction.

**Correctness under concurrency**:
- "Next ticket" is one `UPDATE … WHERE id = (SELECT … ORDER BY priority, due date FOR UPDATE SKIP LOCKED LIMIT 1)`. Twenty agents clicking at once get twenty different tickets and nobody blocks. Tested with 12 concurrent claims.
- Agent edits carry the version they were based on. `@Version` optimistic locking turns a stale edit into `409 STALE_VERSION` instead of a lost update.
- Background workers and agents writing the same ticket take the row lock (`SELECT … FOR UPDATE`) first, so they queue rather than failing each other's version check.
- Domain events are published to RabbitMQ and WebSockets only **after commit** (`@TransactionalEventListener`), so no client or worker ever sees a rolled-back change. A sweeper re-drives anything lost between commit and publish; every handler is idempotent.

**Two kinds of users, two security chains**:
- **Customers** (`/api/**`): stateless OAuth2 resource server with JWT scope `tickets`.
- **Agents** (`/agent/**`): browser sign-in with **OpenID Connect** (Keycloak realm included), server-side session, and cookie CSRF protection. IdP roles (`roles` or Keycloak's `realm_access.roles`) map to `ROLE_AGENT`, so the IdP decides who's an agent.
- Bearer JWTs with `roles: [agent]` also work for tooling, and those requests skip CSRF because they carry no cookie.
- Provider endpoints are configured explicitly, with no discovery call at startup, so the browser-facing and in-cluster Keycloak URLs can differ.

**Search and caching**:
- Tickets have a weighted `tsvector` generated column (subject > body) with a GIN index. Search uses `websearch_to_tsquery`, so "refunds" finds "refunded", and returns `ts_headline` snippets.
- Dashboard stats are `@Cacheable` in Redis for 10 seconds as typed JSON, shared by all replicas: N agents polling cost one query per TTL.

## API

| | Method | Path | |
|---|---|---|---|
| Customer | POST | `/api/tickets` | `{subject, body}` |
| | GET | `/api/tickets`, `/api/tickets/{id}` | own tickets, public messages only |
| | POST | `/api/tickets/{id}/messages` | reply (re-opens the ticket) |
| Agent | GET | `/agent/api/queue` | open tickets |
| | POST | `/agent/api/queue/next` | claim the most urgent unassigned ticket |
| | GET | `/agent/api/tickets/{id}` | full view, including internal notes and AI draft |
| | POST | `/agent/api/tickets/{id}/messages` | `{body, internal}` |
| | PATCH | `/agent/api/tickets/{id}` | `{version, status?, priority?, assigneeId?}` |
| | GET | `/agent/api/search?q=` | full-text search with highlights |
| | GET | `/agent/api/stats` | cached dashboard numbers |
| WebSocket | STOMP | `/ws` | `/topic/queue` (agents), `/topic/tickets.{id}` (owner + agents), `/topic/tickets.{id}.internal` (agents) |

## Run it

```bash
ANTHROPIC_API_KEY=sk-ant-... docker compose up --build    # omit the key for rule-based triage
```

| URL | Credentials |
|---|---|
| Agent sign-in: http://localhost:8080/agent/api/me | Keycloak `sara` / `sara` (agent). `omar` / `omar` is not an agent and gets 403. |
| RabbitMQ: :15672 | guest / guest |
| Grafana :3000 · Jaeger :16686 · Prometheus :9090 | none |

Customer token for the API:
```bash
curl -s -XPOST localhost:8080/dev/token -H 'content-type: application/json' -d '{"subject":"alice"}'
```

## Tests

`./mvnw verify` runs 26 tests against real **PostgreSQL, Redis and RabbitMQ (with the STOMP plugin)** via Testcontainers. SLAs are shortened to seconds. They cover:
- **WebSockets**: real STOMP clients receive live replies but never internal notes, and are refused other customers' topics, the agent queue, or connecting without a token.
- **SLA**: an unanswered ticket breaches and escalates; an answered one doesn't; a re-prioritised ticket's old timer is ignored.
- **Triage**: asynchronous triage end to end; transient failures retried exactly 3 times and then dead-lettered; Claude request shape (structured output, injection handling), typed parsing, refusal fallback, and rate-limit classification (SDK mocked, no network).
- **Agents and access**: concurrent "next ticket" claims, priority ordering, stale-version 409, full-text search, Redis caching, OIDC role mapping, CSRF on session writes, customer isolation.

## Observability

- **Metrics**: `desk_sla_breaches_total`, `desk_triage_seconds{outcome=ok|fallback|error}`, HTTP and RabbitMQ listener metrics, and RabbitMQ's own Prometheus endpoint. Alert rules are in `ops/alerts.yml`.
- **Tracing**: OpenTelemetry traces flow through RabbitMQ (observation enabled on template and listeners), so a trace covers request → triage worker → Claude call.
- **Logs**: structured ECS JSON.

## Deploy

`helm/relaydesk`: probes, graceful shutdown, non-root and read-only filesystem, HPA, PodDisruptionBudget and an optional ServiceMonitor. With more than one replica, keep `RELAYDESK_WS_RELAY=true`. CI (GitHub Actions) runs the suite, lints the chart and builds the image.
