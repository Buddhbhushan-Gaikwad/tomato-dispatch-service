---
sessionId: session-261221-131328-dq06
---

# Requirements

### Overview & Goals
Build Tomato's authenticated AI customer-support capability inside the existing Spring Boot application. Because this checkout contains only the application shell, the approved scope includes the minimum customer/order/restaurant/payment/rider/tracking/dispatch/admin foundations needed to provide real support answers, plus the support module itself.

### Scope
- Build a production-oriented customer-support assistant and the real commerce/operations workflows it depends on within the existing Spring Boot modular monolith; do not create microservices, placeholder entities, or mock domain services that fabricate business data. During the initial design review, only `.junie/plans/tomato-ai-customer-support.md` was to be modified; implementation is now proceeding under the approved plan and gates.
- Preserve established contracts: `POST /api/eval/actors`; `GET /api/riders/{id}/offers`; `POST /api/riders/{id}/offers/{offerId}/accept`; `POST /api/orders`; `POST /api/orders/{id}/status`; `GET /api/orders/{id}`; and `POST /api/payments/webhook`. Keep established routes, payload fields, lifecycle, authentication where specified, and idempotency. Label proposed and unspecified behaviors separately.
- Implement only `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`, with no `ASSIGNED`, cancellation, or other order state; implement durable asynchronous dispatch, exactly 30-second offer expiry, 60-second rider-offline detection, nearest eligible rider matching, atomic assignment, and capacity protection.
- Implement payment webhook HMAC-SHA256 verification over the raw request body with constant-time signature comparison and idempotent duplicate-event processing.
- Implement the listed support/conversation/ticket APIs in later steps. Cancellation support remains conditional on an approved business rule compatible with the exact five-state order lifecycle; do not promise or implement cancellation behavior before that approval.
- Use the owner-confirmed JWT claim `roles` (`$.roles`, array of case-sensitive role strings) mapped only to matching `ROLE_*` authorities. Enforce role and ownership boundaries for order/rider APIs as specified; leave actor endpoint auth and rider-offer auth/response semantics approval-gated.
- Add Gemini and OpenAI behind a provider abstraction with environment-only credentials, provider timeouts, bounded tool-call iterations, safe failures, and interaction logging. Persist conversations, messages, tickets, ticket messages, and AI interaction logs with Flyway migrations; document APIs in Swagger/OpenAPI.

### Acceptance Criteria
- Preserve known evaluation, rider-offer, order, and webhook routes/fields/behaviors listed in the corrected inventory. Treat additional response fields, status/error mappings, actor/rider authentication, Redis seeding, webhook timestamp tolerance, and retry semantics as proposed or unspecified until separately approved.
- Order transitions follow only `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`; actual order creation remains blocked until a catalog source, pricing configuration, and quantity limits are approved and available. No mock catalog, prices, or domain results are permitted.
- Dispatch is durable and asynchronous, expires offers after 30 seconds, treats riders as offline after 60 seconds without a valid update, selects the nearest eligible rider, and prevents duplicate assignment or capacity overrun under concurrent work.
- Webhook signatures are verified against the unmodified raw body using HMAC-SHA256 and constant-time comparison; duplicate events do not repeat business effects.
- All customer identity and ownership checks derive from authenticated security context. AI tools call only `CustomerSupportFacade`, which enforces ownership and delegates to domain application services; tools and providers never authorize using supplied customer IDs or access repositories.
- Do not implement or claim cancellation behavior until an authoritative compatible rule is separately approved. If approved later, require explicit customer confirmation, execute through the Order application service, and report success only after commit.
- Missing/stale data, provider failure, invalid tool arguments, prompt injection, duplicate requests, and unresolved/sensitive issues fail safely or escalate. Logs capture tool execution outcomes, latency, and failures without leaking secrets or other customers' data.
- Customer, support-agent, and admin access boundaries are tested; authorized staff can manage tickets/escalations and review unresolved cases and AI interaction logs.

### Incremental Approval Gate
Keep all five implementation steps independently gated. Step 1 is complete. The Step 2 plan and complete schema were separate prerequisites and are now explicitly approved; Step 2 remains in progress, with individual contract and external-provider gates still applying. The owner has confirmed the exact JWT `roles` claim mapping for future role-dependent authorization. After each approved step, report all changed files, architectural decisions, actual build/test results, limitations, and implemented API examples (or state that no API was added), then stop for approval.

# Technical Design

### Current Implementation
The checkout is a Spring Boot 4.2.1 / Java 21 modular-monolith shell. Production code consists of `src/main/java/com/tomato/TomatoApplication.java`, `config/SecurityConfig.java`, and `config/ApiExceptionHandler.java`; `application.yaml` configures environment-backed PostgreSQL, Redis, Flyway, and issuer-based JWT validation. `pom.xml` includes Web, Security/OAuth2 resource server, Validation, JPA, Redis, Flyway/PostgreSQL, Springdoc, and test dependencies. Tests include `TomatoApplicationTests`, `SecurityConfigTests`, and the guarded PostgreSQL migration test. The approved V1 commerce schema migration now exists; domain entities/services/controllers/repositories, dispatch, and payment-webhook implementation are still absent. The user has supplied authoritative route/payload/lifecycle/idempotency details for evaluation actors, rider offers, orders, and the payment webhook; the inventory below distinguishes those facts from unapproved proposals and genuinely unspecified behavior.

### Key Decisions
- Keep one modular monolith with real domain-owned application services and persistence. No unnecessary microservices, fake business data, or placeholder service implementations.
- Use `CustomerSupportFacade` as the only boundary called by AI tools. It obtains customer identity from Spring Security, enforces ownership, delegates to domain application services, and returns minimized results; AI orchestration/tools never access repositories.
- Keep issuer-based JWT validation and use the explicitly owner-confirmed `roles` array claim at `$.roles`, with exact accepted values `CUSTOMER`, `RESTAURANT`, `RIDER`, `SUPPORT_AGENT`, and `ADMIN` mapped to matching `ROLE_*` authorities. Reject missing, empty, malformed, or unsupported values. Do not accept role inputs from request data.
- Use durable asynchronous dispatch in the monolith (transactional persistence/outbox plus retryable processing), Redis-backed live rider locations, atomic order assignment, exact offer/offline thresholds, and capacity checks.
- Preserve the exact order lifecycle `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`; model only transitions required by the established contract and do not add competing order states.
- Verify payment webhooks over the raw request bytes with HMAC-SHA256 and constant-time signature comparison; persist event identity/processing state to make duplicate delivery idempotent.
- Define configurable `AIProvider` implementations for Gemini/OpenAI, with environment-only secrets, bounded provider/tool calls, timeouts, and fail-safe behavior.

### Contract Inventory

Classification labels: **Established** means explicitly supplied by the owner; **Confirmed** means the owner expressly confirmed a proposed contract; **Proposed** means a design recommendation awaiting approval; **Unspecified** means no behavior is authorized yet.

| Endpoint | Request and headers | Response | Auth / validation / side effects | Status, idempotency, and remaining details |
|---|---|---|---|---|
| `POST /api/eval/actors` | **Established:** JSON fields `riders`, `restaurants`, `customers`, `near:{lat,lng}`, `rider_capacity`; example numbers are illustrative. | **Established:** arrays `riders:[{id,token,capacity}]`, `restaurants:[{id,token}]`, `customers:[{id,token}]`; actor `id` and `token` are strings. | **Established:** create persistent records, exact requested actor counts/capacity, valid JWTs, deployment-flag gating; no fabricated actors. **Unspecified:** auth, count bounds/zero behavior, all-or-nothing transaction, failure behavior, `near` meaning/location writes. | Success/error statuses and bodies unspecified. **Proposed:** `TOMATO_EVAL_ACTORS_ENABLED`, default false; allow endpoint only in explicitly enabled evaluation deployments. Token issuance mechanism remains unresolved; see JWT section. No idempotency contract. |
| `GET /api/riders/{id}/offers` | **Established:** no body; rider ID path parameter. | **Established:** exactly `{"offers":[{"offer_id":"...","order_id":"..."}]}`; no extra public fields. | **Established:** list offers for specified rider; only eligible pending offers actionable; expire at 30 seconds. **Unspecified:** authentication/path-subject rule, admin access, pagination, expired offer visibility. | HTTP status and empty-list semantics unspecified. **Proposed:** `200 {"offers":[]}` when empty; require RIDER and subject/path match. |
| `POST /api/riders/{id}/offers/{offerId}/accept` | **Established:** route; request body unspecified. | **Unspecified.** **Proposed:** after committed assignment return `200 {"offer_id":"...","order_id":"..."}`. | **Established:** only assigned rider may accept; late, ineligible, duplicate/concurrent assignment and capacity overrun must not succeed; no success before commit. Auth details and duplicate-accept semantics unspecified. | Expiry exactly 30 seconds. Status/error bodies for expiry, wrong rider, race, capacity, and duplicate acceptance unspecified. |
| `POST /api/orders` | **Established:** authenticated CUSTOMER; `Authorization: Bearer`, `Idempotency-Key`, `Content-Type: application/json`; body `{restaurant_id,delivery_address,delivery_location:{lat,lng},items:[{menu_item_id,quantity}]}`. Reject client customer/pricing fields as trusted inputs. | **Established:** success `201` with required `{id,status,total}`; initial status `PLACED`. | **Established:** restaurant exists/active; latitude `[-90,90]`, longitude `[-180,180]`; one or more items; each menu item exists, available, belongs to restaurant; positive integer quantity; server reads trusted catalog/prices and snapshots names/prices. | **Confirmed:** key scope `UNIQUE(customer_id,idempotency_key)`; same payload replays prior result, changed payload `409`, different keys intentionally create separate orders, concurrency creates at most one. Store canonical request hash and result snapshot transactionally. **Proposed other errors:** `400` malformed/invalid body or key, `401` missing/invalid JWT, `403` not CUSTOMER, `404` restaurant/item absent, `500` unexpected. Quantity caps and exact fee/tax source/values unresolved. INR, `BigDecimal`, `NUMERIC(12,2)`, scale 2, and `HALF_UP` are owner-approved.
| `POST /api/orders/{id}/status` | **Established:** authenticated JWT; JSON `{status}`. | **Established:** `200 {id,status,total}` after successful transition. | **Established:** RESTAURANT own order `PLACED→ACCEPTED→READY`; RIDER assigned to order `READY→PICKED_UP→DELIVERED`; CUSTOMER cannot transition. ADMIN access requires separately authorized/audited operational rules. | Only lifecycle states listed are allowed. **Proposed** errors: `400` missing/malformed/invalid status, `401` missing/invalid JWT, `403` role/ownership denied, `404` order absent, `409` illegal/racing transition or unmet prerequisite, `500` unexpected. Centralized error-body shape applies; exact extended error semantics await approval. |
| `GET /api/orders/{id}` | **Established:** authenticated JWT; no body. CUSTOMER sees own order, RESTAURANT its orders, RIDER assigned orders; never accept user-supplied identity for ownership. | **Established:** `id`, `status`, `total` mandatory. **Proposed:** additionally restaurant `{id,name}`, item snapshots `{menu_item_id,name,quantity,unit_price,subtotal}`, and `created_at`; each added field needs confirmation. | ADMIN has authorized operational access subject to audit and sensitive-data restrictions; exact policy remains unspecified. | **Proposed:** `200` success; error mapping mirrors order access policy but is not an established contract. |
| `POST /api/payments/webhook` | **Established:** raw JSON `{"id":"...","type":"payment.succeeded","data":{"order_id":102,"amount":500}}`; header `X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256>`; sign `<t>.<raw body>` with deployment secret. | Success, duplicate, and error bodies/statuses **unspecified**. | **Established:** verify unmodified bytes before processing; HMAC-SHA256 and constant-time compare; validate event ID/order/amount/type; transactionally apply payment; durable event-ID idempotency; never log secret/signature. | Timestamp tolerance/replay window, missing/malformed header behavior, unknown type/order, amount mismatch, same-ID/different-body, duplicate response, and provider retry expectations are **unspecified**. No invented codes/bodies or tolerance. Secret value `whsec_aiopen_r2_test` is deployment input only; propose env name `TOMATO_PAYMENT_WEBHOOK_SECRET`, no default. |

**JWT authorization contract — Confirmed:** claim `roles` at `$.roles`, JSON array of case-sensitive strings only; accepted values `CUSTOMER`, `RESTAURANT`, `RIDER`, `SUPPORT_AGENT`, `ADMIN`; map each solely to its corresponding `ROLE_*`; reject absent, empty, malformed, or unknown values. No alternate `role`, `scope`, or `authorities` claim and no request-supplied role. Evaluation-token signing/issuer configuration remains **Unspecified** because issuer, algorithm, keys, audience, subject mapping, and lifetime are not established.

### API examples for review
Examples using the values already present in the supplied contract are illustrative only; they are not seed data or authorization to invent catalog records.

`POST /api/eval/actors` — request and response shapes are established; status/auth/error details remain unresolved:
```json
{"riders":10,"restaurants":5,"customers":20,"near":{"lat":18.52,"lng":73.85},"rider_capacity":2}
```
```json
{"riders":[{"id":"...","token":"...","capacity":2}],"restaurants":[{"id":"...","token":"..."}],"customers":[{"id":"...","token":"..."}]}
```

`GET /api/riders/{id}/offers` — established response shape; empty-list code/body semantics remain proposed:
```json
{"offers":[{"offer_id":"...","order_id":"..."}]}
```

`POST /api/riders/{id}/offers/{offerId}/accept` — request body and response are unspecified. Proposed empty request body and committed-success response (approval required):
```json
{"offer_id":"...","order_id":"..."}
```

`POST /api/orders` — established request fields and required headers (`Authorization`, `Idempotency-Key`, `Content-Type`):
```json
{"restaurant_id":101,"delivery_address":"Latur, Maharashtra","delivery_location":{"lat":18.4088,"lng":76.5604},"items":[{"menu_item_id":501,"quantity":2},{"menu_item_id":502,"quantity":1}]}
```
Established success is HTTP `201` with mandatory fields:
```json
{"id":102,"status":"PLACED","total":500.00}
```

`POST /api/orders/{id}/status` — established request and success shape:
```json
{"status":"READY"}
```
```json
{"id":102,"status":"READY","total":500.00}
```
`GET /api/orders/{id}` — only `id`, `status`, and `total` are confirmed mandatory; the expanded response below is proposed.

`POST /api/payments/webhook` — established raw body and signature-header format; response behavior is unspecified:
```http
X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256>
```
```json
{"id":"...","type":"payment.succeeded","data":{"order_id":102,"amount":500}}
```
The digest is HMAC-SHA256 over `<t>.<exact raw body>` using the deployment-provided secret.

Proposed rider availability route (not established; approval required):
```http
PUT /api/riders/{id}/availability
```
```json
{"available":true}
```
Recommended authorization is RIDER with JWT subject matching `{id}`; account activation remains ADMIN-controlled. Response and errors require approval.

Proposed rider location-ingestion route (not an established endpoint; approval required because no live-location producer contract exists):
```http
PUT /api/riders/{id}/location
```
```json
{"lat":18.52,"lng":73.85}
```
Proposed response is no content after accepting a valid update; the server, not the client, records observation time. Authentication, status/body, validation, throttling, and client source remain subject to approval.

**Proposed expanded `GET /api/orders/{id}` response:**
```json
{
  "id": 102,
  "status": "PICKED_UP",
  "total": 500.00,
  "restaurant": {"id": 101, "name": "Tomato Kitchen"},
  "items": [
    {"menu_item_id": 501, "name": "Paneer Pizza", "quantity": 2, "unit_price": 200.00, "subtotal": 400.00},
    {"menu_item_id": 502, "name": "Cold Coffee", "quantity": 1, "unit_price": 100.00, "subtotal": 100.00}
  ],
  "created_at": "2026-12-21T10:30:00Z"
}
```
Only `id`, `status`, and `total` are established required fields; every other field above is proposed and awaits owner confirmation.

**Order status/validation distinction:** coordinate ranges, required order fields, menu availability/ownership, positive quantity, and customer-scoped idempotency are established. The exact quantity caps, other order-create error mapping, common error response details beyond current validation `ProblemDetail`, admin order policy, identifier JSON type compatibility, and expanded GET fields remain proposed/unresolved.

**Catalog prerequisite:** no established restaurant/menu onboarding or import mechanism exists. Existing active restaurant and available menu item records must come from an approved real catalog source; Step 2 must not synthesize rows/prices to make order creation appear operational.

### Proposed Changes
Step 2 implements only approved real commerce/operations behavior; it excludes support/AI. The recommended architecture is a modular monolith with authenticated REST adapters, domain application services, PostgreSQL-owned durable state, Redis-owned live rider position, and a PostgreSQL transactional outbox/worker for asynchronous dispatch. Add an actor-subject resolver and the confirmed JWT roles converter before role-protected operations. Order and payment changes run transactionally; order creation remains unavailable until verified restaurant identities, real catalog data, configured fee/tax inputs, and quantity limits are available. Dispatch remains disabled until its trigger, live-location producer, retry configuration, and offer API edge semantics are approved. Do not add cancellation or an `ASSIGNED` order state. Later support work remains in Steps 3–5.

### Data Models / Contracts
- The complete column-level commerce schema below is owner-approved and its core V1 migration has been created. Schema-dependent entities may be added incrementally; conditional tables and operational flows retain their individual gates.
- `IdempotencyRecord` stores `(customer_id,idempotency_key)`, SHA-256 canonical-request hash, order reference, and create-response snapshot. The unique constraint plus one transaction prevents concurrent duplicate orders.
- `PaymentWebhookEvent.event_id` is the durable idempotency key; insert the event and apply payment changes in one transaction. Compare canonical validated-event hashes for same-ID deliveries without repeating effects; proposed duplicate/conflict responses are detailed in the approval-gated webhook section.
- `RiderAssignment.order_id` is unique. Lock order then rider consistently, recheck offer/eligibility, atomically increment the proposed rider occupancy counter, and commit assignment plus offer acceptance together. Retain assignment history; no reassignment is assumed.
- Insert dispatch work in the same PostgreSQL transaction as the owner-approved triggering transition. Workers claim due rows with `FOR UPDATE SKIP LOCKED` and a lease, increment attempts, and schedule retries through `available_at`; retry delays/max-attempt policy require approval/configuration. Use the outbox for Redis location seeding only if the owner approves the proposed `near` behavior.
- Rider coordinates and server-observed time live in Redis GEO plus a timestamp record, not PostgreSQL. Rider clients are required to ping every 5 seconds; locations at least 60 seconds old are offline. The location-ingestion route is proposed and must be approved before live tracking/dispatch is enabled.
- Evaluation actors must use the configured external issuer only. If it cannot provision actors and issue compatible role-bearing tokens, leave actor-token generation blocked and request an issuer contract; do not use application-issued tokens without your separate explicit approval.

### Transaction, Concurrency, and Error Handling
- **Authentication:** retain issuer/signature/expiry validation in the existing Resource Server; add a strict `roles`-array converter for the five confirmed case-sensitive values. Reject missing, empty, non-array, non-string, lowercase, or unsupported values. Resolve `sub` through `actor_identity`; enforce subtype ownership in services. Do not change `iss`/audience or token issuance without configuration approval.
- **Order creation:** one PostgreSQL transaction reads/locks the active restaurant and available menu items, computes using only approved pricing inputs, inserts order and immutable item snapshots, and stores the customer/key/hash/response snapshot. The unique `(customer_id,idempotency_key)` constraint serializes races; after a conflict, compare request hash and return the stored result only for the same payload. Never commit an order without its idempotency record.
- **Order status:** lock the order row, authorize the matching restaurant or assigned rider identity, validate exactly one permitted next transition, and update status/timestamp atomically. If the `ACCEPTED` dispatch trigger is approved, insert its outbox record in the same transaction. Do not use any extra order state.
- **Offer acceptance:** lock order first, then rider in a consistent order; lock/recheck the offer, require `now < expires_at`, require active/fresh/eligible rider and open order, and atomically claim capacity, mark offer accepted, and insert the unique assignment. Return success only after commit. All competing acceptances observe the committed winner or a conflict and cannot exceed capacity.
- **Outbox processing:** claim due rows in short PostgreSQL transactions using `FOR UPDATE SKIP LOCKED` plus a lease token; perform Redis/dispatch side effects idempotently outside the claim transaction; acknowledge or reschedule in a new transaction. Reclaim expired leases and dead-letter/alert only under approved configured retry values.
- **Webhook:** read exact bytes and signature header; validate header syntax and HMAC-SHA256 over the supplied timestamp text plus `.` plus exact bytes using constant-time byte comparison before JSON parsing. Then validate event fields and transactionally insert event ID/canonical validated-event hash and apply payment changes. Unique event ID prevents repeat effects; compare normalized business fields for same-ID deliveries. Recommended response behavior is specified in the approval-gated webhook decision section.
- **Rider location:** update GEO membership and server-observed timestamp atomically within Redis (e.g. one script); do not accept client observation time as truth. Missing, invalid, future-derived, or `age >= 60 seconds` records are ineligible. Redis is not enlisted in PostgreSQL transactions; use approved outbox/compensation semantics for initial seeding.
- **Errors and logs:** use existing centralized validation `ProblemDetail` for request validation and add typed domain error mapping only for approved status contracts. The order-status proposed mapping is `400/401/403/404/409/500`; webhook bodies/statuses remain unspecified. Log correlation/event IDs and sanitized outcomes, never JWTs, webhook secrets/signatures, raw sensitive payloads, delivery addresses, or other customers' data.

### Commerce Schema — Owner Approved

The owner approved this complete column-level schema as the baseline for the first migration; `V1__create_commerce_operations_schema.sql` has been created from the approved core tables. Actor identities, orders, menu items, offers, assignments, payments, and other independent records use `BIGINT` keys; customer/restaurant/rider subtype tables reuse `actor_identity.id`. Order and catalog IDs follow the supplied integer examples, while evaluation actor IDs serialize as strings. The owner approved INR, PostgreSQL `NUMERIC(12,2)`, Java `BigDecimal`, scale 2, and `HALF_UP` rounding. Instants use `TIMESTAMPTZ`. No high-frequency rider coordinates are stored here. Conditional refund and admin-audit tables remain excluded; unresolved public behavior and external inputs remain separately gated.

#### `actor_identity` — recommended shared JWT-subject mapping
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK; shared durable actor key used by the actor-specific tables and JWT subject resolver. |
| `subject` | `VARCHAR(255) NOT NULL` | Unique subject from the configured issuer; resolved from JWT `sub`, never supplied by a request body. Length is a proposal and must match issuer limits. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Identity-link audit. |
PK `id`; unique constraint/index `UNIQUE(subject)`. No role is stored here: signed JWT `roles` remains authoritative, and application authorization additionally verifies that the resolved identity has the corresponding domain row. Identity creation and issuer provisioning are not one atomic transaction; use the approved issuer integration and an explicit compensation/retry policy. This extra table prevents ambiguous per-table subject resolution and lets domain actor IDs remain numeric while evaluation responses serialize IDs as strings.

#### `customer`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT NOT NULL` | PK and FK to `actor_identity(id)`; customer principal/domain identifier. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Actor creation/audit. |
Relationship: one customer identity to many orders and idempotency records. No PII fields are added because no profile data contract is established. Indexes: PK/FK only initially.

#### `restaurant`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT NOT NULL` | PK and FK to `actor_identity(id)`; restaurant principal/domain identifier referenced by orders and menu items. |
| `name` | `TEXT NULL` | Catalog display name; nullable only so evaluation actor creation does not fabricate a name. An orderable restaurant must have an approved nonblank name and be active. |
| `active` | `BOOLEAN NOT NULL DEFAULT FALSE` | Order validation; fail-closed until approved catalog onboarding activates it. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Catalog/actor audit. |
Relationships: one restaurant identity to many menu items and orders. Index `(active,id)` for active catalog lookup. Restaurant-to-owner/issuer identity association and who may activate it are unresolved; the proposed admin catalog API must link a pre-provisioned restaurant principal or use a separately approved ownership model.

#### `menu_item` — required by the supplied order-create contract
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK; order request `menu_item_id`. |
| `restaurant_id` | `BIGINT NOT NULL` | FK to `restaurant(id)` with delete restricted; catalog ownership validation. |
| `name` | `TEXT NOT NULL` | Trusted item name and order snapshot source. |
| `unit_price` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Trusted server-side pricing source; exact currency/precision awaits approval. |
| `currency_code` | `CHAR(3) NOT NULL` **proposed** | Currency of this price; must match the approved restaurant/order pricing policy. |
| `available` | `BOOLEAN NOT NULL DEFAULT FALSE` | Order validation; fail-closed default is proposed. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Catalog audit. |
Relationship: restaurant 1-to-many menu items; menu item 1-to-many order-item snapshots. Index `(restaurant_id,available)` for menu validation/listing. Catalog create/update endpoints are not established.

#### `rider`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT NOT NULL` | PK and FK to `actor_identity(id)`; rider principal/path identifier. |
| `capacity` | `INTEGER NOT NULL` | Requested/configured concurrent-delivery capacity; proposed check `capacity >= 0` pending zero-capacity approval. |
| `active` | `BOOLEAN NOT NULL DEFAULT FALSE` | ADMIN-enabled account; evaluation activation semantics require approval. |
| `available` | `BOOLEAN NOT NULL DEFAULT FALSE` | Rider-controlled on-shift/accepting-work flag; proposed API and meaning require approval. |
| `active_assignment_count` | `INTEGER NOT NULL DEFAULT 0` | Transactionally maintained occupancy counter; checks `0 <= active_assignment_count <= capacity`; atomic conditional increment prevents concurrent over-assignment. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Actor audit. |
Relationship: rider 1-to-many offers and historical assignments. Index `(active,available,id)` for candidate selection. No coordinates or high-frequency last-seen data are stored in PostgreSQL.

#### `order_record` (SQL name avoids reserved word `order`)
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK; API `id` and webhook `data.order_id`. |
| `customer_id` | `BIGINT NOT NULL` | FK `customer(id)`; authenticated ownership/idempotency scope. |
| `restaurant_id` | `BIGINT NOT NULL` | FK `restaurant(id)`; active-restaurant validation. |
| `status` | `VARCHAR(16) NOT NULL DEFAULT 'PLACED'` | Check permits only `PLACED`,`ACCEPTED`,`READY`,`PICKED_UP`,`DELIVERED`; no `ASSIGNED` or cancellation state. |
| `delivery_address` | `TEXT NOT NULL` | Order request snapshot. |
| `delivery_lat` | `NUMERIC(9,6) NOT NULL` **proposed precision** | Destination; check `-90 <= value <= 90`. |
| `delivery_lng` | `NUMERIC(9,6) NOT NULL` **proposed precision** | Destination; check `-180 <= value <= 180`. |
| `currency_code` | `CHAR(3) NOT NULL` **proposed** | Currency for persisted pricing; exact value remains unapproved. |
| `pricing_policy_version` | `TEXT NOT NULL` | Identifies the approved pricing rule/configuration applied at order creation; no value is supplied until policy is approved. |
| `pricing_policy_snapshot` | `JSONB NOT NULL` **proposed** | Immutable applied policy inputs/identifiers for audit and historical reproducibility; schema validation is application-owned and must exclude secrets. |
| `item_subtotal` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Sum of trusted item snapshots. |
| `delivery_fee` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Applied server-side fee; policy unresolved. |
| `tax_amount` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Applied server-side tax; source/rate unresolved. |
| `total` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Established API total; equals subtotal + fee + tax under approved policy. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Creation/dispatch ordering. |
| `updated_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Lifecycle audit. |
Relationships: customer 1-to-many orders; restaurant 1-to-many orders; one order to item snapshots, payment attempts, offers, assignments, outbox, and webhook events. FKs use `ON DELETE RESTRICT`. Indexes `(customer_id,created_at DESC)`, `(restaurant_id,status,created_at)`, `(status,created_at)`. State sequence is enforced transactionally in application services; DB check restricts vocabulary only. `currency_code` and `pricing_policy_version` are required snapshots only if their proposed columns are approved; fee/tax values must be sourced from the approved version, not a hardcoded default.

#### `order_item`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK. |
| `order_id` | `BIGINT NOT NULL` | FK `order_record(id)`; order line ownership. |
| `menu_item_id` | `BIGINT NOT NULL` | FK `menu_item(id)` with delete restricted; source catalog identity. |
| `item_name_snapshot` | `TEXT NOT NULL` | Historical name unaffected by catalog rename. |
| `quantity` | `INTEGER NOT NULL` | `CHECK (quantity > 0)`; upper limit unresolved. |
| `unit_price_snapshot` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Historical trusted unit price. |
| `line_subtotal` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Persisted line calculation under approved rounding policy. |
Relationships: order 1-to-many items; menu item 1-to-many snapshots. Indexes `(order_id,id)`, `(menu_item_id)`; duplicate item lines are not prohibited because repeated-ID behavior is unspecified.

#### `payment`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK. |
| `order_id` | `BIGINT NOT NULL` | FK `order_record(id)`; payment-to-order linkage. |
| `source_event_id` | `TEXT NOT NULL` | Unique FK to `payment_webhook_event(event_id)`; identifies the exact verified event that created/updated this payment record. |
| `amount` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Verified webhook/payment amount. |
| `currency_code` | `CHAR(3) NOT NULL` **proposed** | Currency resolved from approved order/provider configuration; webhook body has no currency field. |
| `status` | `TEXT NOT NULL` | Payment lifecycle storage; mapping beyond the established `payment.succeeded` event is not established; no enum/check proposed. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Payment audit. |
| `updated_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Payment audit. |
Relationship/cardinality: order 1-to-many payment records is the proposed schema because payment-attempt identity/retry semantics are absent; no uniqueness on `order_id` is proposed until the payment provider contract defines whether attempts can coexist. Each payment references its unique source webhook event; create `payment_webhook_event` before `payment` in the migration. Index `(order_id,created_at DESC)`.

#### `refund`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK. |
| `payment_id` | `BIGINT NOT NULL` | FK `payment(id)` with delete restricted. |
| `amount` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Refund amount; source precision/currency awaits approval. |
| `status` | `TEXT NOT NULL` | Refund status storage; allowed values/transitions unspecified, so no enum/check/default. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Record audit. |
| `updated_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Status-change audit. |
Proposed relationship: payment 1-to-many refunds; index `(payment_id,created_at DESC)`. No refund API/provider behavior is established. This table is conditional; do not create an empty placeholder entity or claim refund operations without an authoritative real workflow/source/status contract.

#### Optional `admin_audit_event` — include only if admin routes are approved
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK. |
| `actor_identity_id` | `BIGINT NOT NULL` | FK `actor_identity(id)`; authenticated administrator/support actor. |
| `action_code` | `VARCHAR(80) NOT NULL` | Auditable operation name; values are implementation-owned and must not contain PII. |
| `resource_type` | `VARCHAR(80) NOT NULL` | Resource category affected/read. |
| `resource_id` | `TEXT NOT NULL` | Target identifier serialized without assuming all public ID types match. |
| `outcome` | `VARCHAR(16) NOT NULL` | Proposed `SUCCEEDED`, `DENIED`, or `FAILED`; exact vocabulary awaits approval. |
| `request_id` | `UUID NULL` | Correlation reference where available. |
| `occurred_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Immutable audit timestamp. |
Relationship: many audit events to one actor identity. Indexes `(actor_identity_id,occurred_at DESC)`, `(resource_type,resource_id,occurred_at DESC)`, and `(action_code,occurred_at DESC)`. Store no request body, delivery address, token, or secret. If this table is selected, successful admin writes should insert audit metadata in the same DB transaction as the mutation; access-denied events need a separate durable transaction. Retention and append-only enforcement require approval. Otherwise, an existing approved durable audit sink is required and admin operations stay disabled until named.

#### `rider_offer`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK and public `offer_id` representation. |
| `order_id` | `BIGINT NOT NULL` | FK `order_record(id)`; candidate order. |
| `rider_id` | `BIGINT NOT NULL` | FK `rider(id)`; offer owner. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Expiry origin. |
| `expires_at` | `TIMESTAMPTZ NOT NULL` | Check `expires_at = created_at + INTERVAL '30 seconds'`; exact expiry. |
| `accepted_at` | `TIMESTAMPTZ NULL` | Acceptance/history; set only in assignment transaction and before expiry. |
| `expired_at` | `TIMESTAMPTZ NULL` | Expiry marker; no offer-state enum added. |
Relationships: order/rider each 1-to-many historical offers. Add `UNIQUE(order_id,rider_id)` so the dispatch worker never sends the same order to the same rider twice, plus unique key `(id,order_id,rider_id)` so assignments can use a composite FK and cannot reference an offer belonging to a different order/rider. Check accepted and expired timestamps are not both set. Partial unique index `(order_id) WHERE accepted_at IS NULL AND expired_at IS NULL` prevents multiple unclosed offers per order; indexes `(rider_id,expires_at)` and `(order_id,created_at DESC)`. Since time-dependent predicates cannot appear in a partial index, the worker/service must mark an expired offer before creating the next; GET/accept must also test `now < expires_at`. No decline semantics are added.

#### `rider_assignment`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK. |
| `order_id` | `BIGINT NOT NULL` | FK `order_record(id)` and `UNIQUE(order_id)`; at most one assignment per order. |
| `rider_id` | `BIGINT NOT NULL` | FK `rider(id)`; assigned rider. |
| `offer_id` | `BIGINT NOT NULL` | FK `rider_offer(id)` and `UNIQUE(offer_id)`; accepted offer. |
| `assigned_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Assignment audit/history. |
Relationships: one order has at most one assignment under this proposal; rider has many historical assignments. Add `UNIQUE(id,order_id,rider_id)` on `rider_offer` and a composite FK `(offer_id,order_id,rider_id)` to that key, plus `UNIQUE(offer_id)`, so the accepted offer, rider and order cannot disagree. Index `(rider_id,assigned_at DESC)`. Reassignment is not supported absent an authoritative contract.

#### `dispatch_outbox_event` — proposed durable dispatch and optional rider-location seed events
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL` | PK. |
| `event_key` | `UUID NOT NULL` | Unique idempotency key for producer/worker deduplication. |
| `event_type` | `VARCHAR(40) NOT NULL` | Proposed allow-list includes `DISPATCH_ORDER` and, only if `near` seeding is approved, `SEED_RIDER_LOCATION`. |
| `order_id` | `BIGINT NULL` | FK `order_record(id)` for dispatch work. |
| `rider_id` | `BIGINT NULL` | FK `rider(id)` for location-seed work. |
| `payload` | `JSONB NOT NULL` | Minimal event data; location seed payload may contain coordinates only, never tokens or secrets. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Enqueue audit. |
| `available_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | First-run/next-retry time. |
| `attempt_count` | `INTEGER NOT NULL DEFAULT 0` | Check `>=0`; retry accounting. |
| `claim_token` | `UUID NULL` | Lease ownership token. |
| `claim_until` | `TIMESTAMPTZ NULL` | Expired worker claim recovery. |
| `processed_at` | `TIMESTAMPTZ NULL` | Completed event marker. |
| `dead_lettered_at` | `TIMESTAMPTZ NULL` | Terminal failure marker after configured retry policy. |
| `last_error` | `TEXT NULL` | Sanitized retry diagnostic; no secrets/PII. |
PK `id`; unique `event_key`; proposed checks restrict `event_type` to approved types, require exactly one target (`order_id` or `rider_id`) to be non-null, and require lease token/expiry to be both null or both present. Partial unique indexes `(order_id,event_type) WHERE order_id IS NOT NULL` and `(rider_id,event_type) WHERE rider_id IS NOT NULL`; due-work index `(available_at,id) WHERE processed_at IS NULL AND dead_lettered_at IS NULL`. FKs to order/rider use `RESTRICT`. One order has at most one event of each type; a rider has at most one seed event of each type. Worker uses short claim transactions, `FOR UPDATE SKIP LOCKED`, lease recovery, bounded configured retries and dead-letter alerting. Retry values/retention remain unapproved.

#### `payment_webhook_event`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `event_id` | `TEXT NOT NULL` | PK; exact payload `id`, unique across deliveries. |
| `event_type` | `TEXT NOT NULL` | Established `payment.succeeded`; unknown-event policy unresolved. |
| `order_id` | `BIGINT NOT NULL` | FK `order_record(id)`; payload order reference. |
| `amount` | `NUMERIC(12,2) NOT NULL` **proposed precision** | Verified amount; precision/compare policy needs approval. |
| `canonical_event_sha256` | `BYTEA NOT NULL` | Check length 32; hash normalized validated business fields (`id`,`type`,`order_id`,`amount`) for same-event idempotency; raw body/signature are not stored. |
| `received_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Receipt audit. |
| `processed_at` | `TIMESTAMPTZ NOT NULL` | Set in transaction applying payment; failure rolls back event and effects. |
Relationship: order 1-to-many event history; `event_id` PK is required idempotency uniqueness. Index `(order_id,received_at DESC)`. Never persist/log secret or signature; raw body retention is not proposed.

#### `idempotency_record`
| Column | SQL type / nullability / default | Keys and purpose |
|---|---|---|
| `customer_id` | `BIGINT NOT NULL` | FK `customer(id)`; authenticated scope. |
| `idempotency_key` | `TEXT NOT NULL` | Required client header. |
| `request_sha256` | `BYTEA NOT NULL` | Check length 32; canonical validated request fingerprint. |
| `order_id` | `BIGINT NOT NULL` | FK `order_record(id)` and `UNIQUE(order_id)`; created result reference. |
| `response_snapshot` | `JSONB NOT NULL` | Original create response for replay after order status changes. |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP` | Audit; expiry/cleanup policy not established. |
PK/unique: `PRIMARY KEY(customer_id,idempotency_key)`; `UNIQUE(order_id)`. Equal hash returns snapshot; different hash maps to proposed `409`. No raw request body is stored.

#### Relationships, indexes, Redis, and approval dependencies
- FKs: customer/restaurant/rider→actor_identity; order→customer/restaurant; menu item→restaurant; item snapshot→order/menu item; payment→order; refund→payment; offer→order/rider; assignment→order/rider/offer (with composite consistency to the matching offer); outbox→order or rider according to its event target; webhook event→order; idempotency→customer/order. Default delete behavior is `RESTRICT` to preserve business/audit history.
- Order uniqueness: `UNIQUE(rider_assignment.order_id)`. Capacity proposal: lock the rider row and atomically increment `active_assignment_count` only while it is below `capacity`; decrement in the same transaction as the approved `DELIVERED` transition. The release transition is proposed and requires approval. DB unique/check constraints plus conditional update are final guards against duplicate assignment and over-capacity.
- Webhook uniqueness: primary key on payload event `id`; insert event and update payment transactionally. Compare canonical validated-event hash; same ID with different business fields is detectable. Response semantics are recommended in the dedicated decision section and require approval.
- Idempotency: unique `(customer_id,idempotency_key)`, canonical SHA-256 request hash, order FK, immutable response snapshot; concurrent losing insert rolls back its order and reads winning result.
- Outbox: transactional enqueue; due-row selection with `SKIP LOCKED`; token/lease prevents stale workers; attempt count, next availability, and dead-letter marker persist retry state. Dispatch trigger and numeric retry policy require approval/configuration.
- Historical offers and assignments remain immutable rows. Offer timestamps record expiry/acceptance; assignment uniqueness means one historical assignment per order. No reassignment/decline workflow is introduced.
- PostgreSQL stores durable actors/catalog/orders/pricing snapshots/payments/refunds/offers/assignments/outbox/webhook/idempotency. Redis GEO stores only latest rider coordinates and last-seen timestamp; `age >= 60 seconds` is offline. `near` seeding is proposed, not established.
- Remaining approval decisions: restaurant identity-provider integration; refund scope/status; payment-to-order cardinality; identifier typing/actor serialization; quantity caps; rider activation/capacity release; outbox retry policy; actor seeding; additional GET fields. The schema and money representation are approved; do not create conditional tables or enable gated behavior without its separate approval.

### Recommended Decisions and Approval Register
These recommendations are not established Tomato contracts unless individually approved. Approval of the plan or schema does not silently approve every public API behavior below; contract-dependent implementation waits for explicit decisions.

**Owner approvals recorded:** Option B ADMIN-controlled catalog API design is approved, subject to the external identity-provider prerequisite below; INR/`BigDecimal`/`NUMERIC(12,2)`/scale-2/`HALF_UP` is approved; and a versioned deployment-configured pricing policy with no hardcoded fee/tax values and fail-closed order creation is approved. Exact fee/tax source and values, quantity limits, and issuer provisioning/verification remain unresolved.

| Decision still open | Practical recommendation | Why / implementation consequence |
|---|---|---|
| Restaurant/menu source and management | **Approved:** ADMIN-controlled catalog APIs, no seed data, and an issuer-provisioned restaurant principal linked before activation. | This is the smallest auditable source without fabricated business data. The API contract is approved, but no identity-provider provisioning/verification integration is supplied; keep restaurant creation, catalog APIs, and order creation blocked until that prerequisite is approved. |
| Evaluation endpoint exposure | Feature flag default `false`; enable only in an isolated evaluation deployment and restrict ingress. When enabled, recommend no prior customer JWT because the endpoint issues the actor tokens, but require an explicit owner decision. | Avoids a production actor/token minting route and avoids a bootstrap deadlock. Auth, disabled response and validation limits remain unestablished. |
| Actor token issuance | Use the configured external issuer only. If it cannot provision actors and issue compatible role-bearing tokens, leave `/api/eval/actors` token generation blocked; do not create or sign tokens in Tomato without separate explicit approval. | Preserves the existing issuer-based Resource Server contract and avoids a second trust root. The issuer, provisioning/token-exchange operation, subject mapping and credentials must be supplied before actor generation. |
| Principal-to-domain mapping | Use the proposed `actor_identity` table with unique issuer `sub`, and actor subtype rows keyed by the same ID; require both a valid signed role and matching subtype row. | Resolves authenticated ownership consistently without accepting IDs from request data. `sub` format and external provisioning integration remain deployment contracts. |
| Evaluation `near` behavior | If approved, create evaluation riders active/available only in the enabled isolated environment and seed each Redis point to the exact supplied `near` coordinate with server time; if omitted, create no location. Persist actors and seed outbox events transactionally, then process Redis writes after commit. | Avoids inventing coordinates/radius and keeps Redis side effects out of the DB transaction. Equal-distance ties use stable rider-ID ordering; seeded points still age out at 60 seconds and do not simulate 5-second pings. Seeding and partial-failure behavior require approval. |
| Rider offer access and responses | Require `RIDER`, resolve JWT `sub`, and require it to match `{id}`; return `200 {"offers":[]}` when empty. Accept uses an empty body; successful committed assignment returns `200 {"offer_id":"…","order_id":"…"}`. Repeat acceptance by the same rider returns the original success result; other conflicts do not assign. | Aligns the path actor with authenticated identity and makes network retries safe. All are recommendations; no new offer response fields are introduced. Approve exact status/error and duplicate semantics. |
| Dispatch trigger | Enqueue one dispatch request transactionally when the restaurant transitions `PLACED → ACCEPTED`; matching/offer delivery then runs asynchronously while the order remains in `ACCEPTED`. | Begins rider matching after the restaurant commits to the order without adding an `ASSIGNED` state. The trigger is not in the established contract and must be approved. |
| Capacity occupancy | Count an assignment against capacity from committed assignment until the order reaches `DELIVERED`; atomically increment/decrement `active_assignment_count` while locking the rider row and transition/order rows in a consistent order. | Makes capacity checks bounded and race-safe; the precise release point is not specified and needs approval. Database checks plus conditional updates are the final guard. |
| Dispatch retries | Use `FOR UPDATE SKIP LOCKED`, a persisted lease, exponential backoff with jitter, bounded attempts from required deployment configuration, and a dead-letter marker/alert; do not invent numeric intervals or attempt counts. | Recovers worker crashes and prevents hot retry loops. Ops must configure the limits before enabling dispatch. |
| Live location ingestion | Use the proposed authenticated `PUT /api/riders/{id}/location` every confirmed 5 seconds, with server-generated observation time, path-subject matching, coordinate validation, and atomic Redis GEO/timestamp update; exclude at `>=60 seconds`. | Supplies real, fresh locations for tracking and nearest-rider selection without high-frequency PostgreSQL writes. Route/body/auth/rate limits and Redis failure behavior remain approval-gated; the cadence and offline threshold are confirmed. |
| Currency and monetary rules | **Approved representation:** INR, Java `BigDecimal`, PostgreSQL `NUMERIC(12,2)`, scale 2, and `HALF_UP`; bind an explicit versioned deployment-configured pricing policy with no hardcoded fee/tax inputs. | The representation and fail-closed configuration approach are approved. Exact fee formula/source, tax authority/rates/rounding basis, and quantity limits remain unresolved; keep order creation unavailable until the required configuration is supplied. |
| Quantity policy | Require explicit configured limits for per-line quantity, distinct lines and total quantity; reject startup or disable order creation if the values are missing. | Prevents unbounded orders without inventing business limits. Owner must provide exact limits. |
| Idempotency canonicalization/key limits | Treat keys as opaque within a documented configured length; canonicalize JSON object-key order and numeric representation, preserve item-array order, hash validated normalized input, and store hash plus immutable response snapshot. | Gives deterministic retries and makes same-payload comparison testable. Key length/allowed characters and whether line order is semantically significant require approval; no exact values are implied. |
| Webhook timestamp/replay handling | Recommend a configurable 300-second timestamp tolerance and canonical validated-event hash; exact duplicate data returns the same success response, and same ID with different business fields conflicts without effects. | Timestamp freshness reduces replay exposure, while canonical event identity avoids treating JSON whitespace/key order as a different payment. Tolerance, comparison fields, responses and provider retry semantics remain unestablished and require approval. |
| Payment/refund model | Treat `payment.succeeded` as the only established event; do not claim payment initiation, failure explanations or refunds until a payment provider/attempt and refund lifecycle contract exists. Keep payment cardinality non-unique until retry semantics are supplied. | Current webhook has no payment-attempt/provider ID or currency, and no refund route/provider. Prevents fabricated status and ambiguous multiple-success handling. |
| Admin order access | Recommend ADMIN read access only with audit logging; no admin status mutation until an explicit audited transition policy is approved. | The order contract says admin access is separately governed; read-only is the safest minimal default. |
| Extra order response/error semantics | Keep only `id`, `status`, `total` mandatory; propose the expanded restaurant/item snapshot/timestamp fields and proposed error mapping separately. Use the existing validation `ProblemDetail` shape where applicable, extending centralized handling only after agreement. | Preserves evaluation compatibility and avoids claiming proposed body/status details as established. |
| Refund table and support scope | Keep the requested refund schema as a conditional proposal, but defer its migration/entity/API until the provider, status lifecycle and authorized operation are defined. No support/AI changes in Step 2. | Avoids a placeholder subsystem and maintains the Step 2 scope boundary. |

**Catalog API reconciliation:** the earlier Option B API sketch is incomplete and is superseded by the final recommendation below. The owner approved the Option B contract: restaurant creation request `{issuer_subject,name}` after an external issuer provisions and verifies the RESTAURANT principal; menu creation uses `{name,unit_price,currency_code,available}`. The API design is approved, but implementation and catalog operations remain blocked until the provider contract is approved and configured.

**Actor and identifier clarifications:** recommend evaluation-created riders be marked active only when the evaluation deployment explicitly enables actor creation; all production activation/availability remains an approved operations contract. Repeated `/api/eval/actors` calls have no idempotency rule, so do not imply replay behavior. Internally use `BIGINT` IDs; serialize actor IDs as strings in the evaluation response, while order request IDs and webhook `order_id` follow their supplied numeric JSON examples. Convert/validate explicitly without changing the public field types.

**Matching and audit recommendations:** use Redis GEO radius search sorted by increasing distance, filter candidates by active status, fresh location and remaining capacity, and break equal-distance ties deterministically by rider ID; do not invent a maximum delivery radius. Offer one rider at a time and advance only after committed acceptance or persisted expiry, subject to approval. Admin order/catalog operations remain disabled until a durable audit sink/policy is approved; the optional `admin_audit_event` schema above is the recommended in-monolith option.

### Final Recommended Decisions and Owner Approval Status
Each decision below separates existing confirmed requirements, the recommended implementation, external prerequisites, and decisions still requiring owner approval. Recommendations already approved by the owner are identified explicitly; approval of a design does not invent an integration, credential, policy value, or operational data source.

#### 1. Catalog ownership and restaurant identity linking
- **Existing confirmed requirements:** order creation requires a real active restaurant and available menu items belonging to that restaurant. Names and prices must come from trusted persisted catalog records; do not invent or seed restaurant/menu data.
- **Recommended implementation:** use ADMIN-controlled catalog management. First provision a RESTAURANT principal through the configured external identity provider and obtain its issuer `sub`. An audited `POST /api/admin/restaurants` proposal accepts `{issuer_subject,name}`; the service verifies the subject/RESTAURANT role through the provider's supported management API, creates `actor_identity` plus an inactive `restaurant` record in one database transaction, and returns the Tomato restaurant ID. ADMIN menu APIs then persist real menu names, exact-decimal prices, currency, and availability; activation is explicit. Price changes apply only to future orders because prior item snapshots remain immutable. No pre-filled catalog records are created.
- **External prerequisites:** provider management API/credential able to verify/provision a RESTAURANT principal; approved audit sink; an authorized operator and actual restaurant/menu information; menu currency and pricing policy.
- **Decisions requiring your approval:** the Option B catalog source and route/request/response/auth design are approved. The identity-provider subject/role verification and linking procedure, disabled/deleted-principal handling, and activation authority remain unresolved; until these are approved and configured, catalog operations and order creation remain unavailable.

#### 2. Pricing, tax, fees, rounding, and quantity limits
- **Existing confirmed requirements:** pricing is calculated by the backend from trusted menu prices; `total = item subtotal + delivery fee + tax`; client-provided prices, fee, tax, subtotal, or total are not trusted. Historical names and prices are snapshotted. The owner has approved INR, `BigDecimal`, `NUMERIC(12,2)`, scale 2, and `HALF_UP`; exact fee formula/source, tax rate/source, and quantity caps remain unresolved.
- **Recommended implementation:** use the approved monetary representation and bind a versioned `PricingPolicy` from deployment-managed configuration, with required fee strategy and approved parameters, tax source/jurisdiction/rates, and policy version. Values come from an owner-approved pricing/tax source, not literals or defaults in code. Store component amounts and the immutable `pricing_policy_snapshot JSONB` in `order_record` for audit/replay. Require configured maximum per-line quantity, distinct item count, and total order quantity; if any are absent, disable order creation rather than invent limits.
- **External prerequisites:** owner-approved tax schedule/source, delivery-fee formula and values, currency/policy version, quantity limits, and deployment configuration management. Never put secrets in policy configuration.
- **Decisions requiring your approval:** provide the fee formula/source, tax authority/rates and rounding basis, and quantity-limit values/configuration. The monetary representation and pricing-snapshot schema are approved. Until the remaining policy inputs are complete, pricing-dependent order creation remains blocked.

#### 3. Evaluation actors, identity mapping, and JWT issuance
- **Existing confirmed requirements:** JWT validation currently uses the external issuer configured through `TOMATO_JWT_ISSUER_URI`. The confirmed authorization claim is `roles`, an array of case-sensitive strings mapped only to the matching `ROLE_*` authorities; missing, malformed, empty, or unsupported values are rejected. Evaluation actors must be persistent and return valid JWTs accepted by the existing Resource Server.
- **Recommended implementation:** Tomato does not sign or mint JWTs. With `TOMATO_EVAL_ACTORS_ENABLED=false` by default and isolated ingress when enabled, the evaluation service calls the configured issuer's documented management/provisioning API using a deployment-held service credential. The issuer creates each requested customer/restaurant/rider identity, assigns its approved role, and returns an access token through its supported issuance or token-exchange flow. Tomato locally validates each returned token with the existing issuer/JWKS validation, checks the exact `roles` claim and `sub`, then persists `actor_identity` and its domain actor row; only after DB commit does it return the issuer-signed token unchanged. Provisioning must be idempotent or support compensating deletion/reconciliation if the DB transaction fails. If the external issuer cannot provision AND issue usable role-bearing tokens for programmatic actors, leave `/api/eval/actors` operationally blocked and ask for an issuer contract; do not introduce application-issued tokens without separate explicit approval.
- **External prerequisites:** issuer identity-management API, token issuance/delegation mechanism, service credential in secret management, configured issuer/JWKS, role assignment support, and provider idempotency/cleanup behavior. Issuer, audience, subject format, signing algorithm and token lifetime remain the issuer's contract; Tomato must not invent them.
- **Decisions requiring your approval:** identify the issuer and approve its actor-provisioning/token-exchange contract, allowed service credential/ingress, partial-failure compensation, actor endpoint auth/count/status semantics, and whether the endpoint may be unauthenticated only in the isolated enabled environment.

#### 4. Rider activation, location registration, and Redis GEO
- **Existing confirmed requirements:** the owner confirms a 5-second rider location ping cadence in this clarification; a rider is offline when no valid location has been observed for `>=60 seconds`. Live coordinates and observation time belong in Redis GEO or an equivalent Redis-backed structure, not high-frequency PostgreSQL rows. Matching may use only current real locations.
- **Recommended implementation:** separate `rider.active` (ADMIN-enabled account) from proposed `rider.available` (authenticated rider is on shift and accepting work). ADMIN activates a provisioned rider; a RIDER-only `PUT /api/riders/{id}/availability` proposal toggles availability after JWT `sub` matches `{id}`. While active and available, the rider client sends `PUT /api/riders/{id}/location` every 5 seconds with `{lat,lng}`; the server validates coordinate bounds, derives observation time, and rejects mismatched identity/inactive riders. A single Redis script updates a shared GEO index (e.g. `tomato:riders:geo`) and per-rider server timestamp atomically. Candidates require active + available + a location age `<60 seconds` + spare capacity. Stale points are excluded immediately and may be cleaned asynchronously; availability alone never makes stale/missing coordinates eligible. Evaluation seeding, if approved, creates active/available riders and writes the supplied `near` point/time through a retryable outbox event; it does not simulate ongoing pings.
- **External prerequisites:** authenticated rider clients capable of 5-second updates, Redis with production TLS/auth and persistence/availability settings, issuer identities with the RIDER role, and approved operational onboarding/availability controls.
- **Decisions requiring your approval:** approve the availability field and endpoint, ADMIN activation workflow, location route/body/status/rate policy, Redis key/retention/cleanup approach, evaluation `near` initialization, and behavior on Redis update failure. The 5-second cadence and 60-second offline boundary are confirmed requirements; other details are recommendations.

#### 5. Dispatch trigger, offer sequencing, retries, and capacity
- **Existing confirmed requirements:** dispatch is asynchronous and durable; select the nearest eligible rider; offers expire exactly 30 seconds after creation; atomic assignment prevents two riders accepting one order; riders never exceed configured capacity. Preserve only `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`; never add `ASSIGNED`.
- **Recommended implementation:** after a restaurant commits `PLACED → ACCEPTED`, insert one `DISPATCH_ORDER` outbox row in the same PostgreSQL transaction; the order stays `ACCEPTED` while matching occurs. A worker claims rows with `FOR UPDATE SKIP LOCKED` and a lease, queries Redis GEO nearest-first, filters active/available/fresh/under-capacity riders, breaks distance ties by rider ID, and creates one pending offer at a time. Add `UNIQUE(order_id,rider_id)` to offer history so an expired rider is not re-offered the same order. At `now >= expires_at`, mark the offer expired and try the next eligible rider. Do not invent a maximum matching radius or a decline API. If there is no candidate, keep the outbox work retryable with a configured delay; use bounded exponential backoff with jitter for transient failures. Reclaim expired leases after worker crashes; after configured retry/deadline exhaustion, dead-letter and alert operations without fabricating assignment or changing order state. On acceptance, increment the rider occupancy counter under row lock; release it in the same transaction as the assigned order reaches `DELIVERED`.
- **External prerequisites:** reliable PostgreSQL and Redis, worker deployment/monitoring, configured retry/dead-letter thresholds, approved location source and rider activation, and operational handling for unresolved dispatches.
- **Decisions requiring your approval:** approve the `ACCEPTED` trigger, sequential one-rider offer policy, no-candidate retry/deadline behavior, retry limits, capacity release at `DELIVERED`, assignment uniqueness/no reassignment, and worker alert/dead-letter handling. Numeric retry/deadline values remain configuration inputs, not hardcoded defaults.

#### 6. Payment webhook timestamp, idempotency, conflicts, and responses
- **Existing confirmed requirements:** `POST /api/payments/webhook`; header `X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256>`; HMAC input is the timestamp text, `.`, and original raw body; verify before parsing with constant-time comparison. The environment-provided secret is not hardcoded. Event ID is the idempotency key; duplicate/concurrent delivery cannot repeat effects; payment changes are transactional. Response codes/bodies, timestamp tolerance, and provider retry policy are not established.
- **Recommended implementation:** require a configured tolerance and recommend 300 seconds (5 minutes) of absolute clock skew; reject missing/malformed signatures or stale timestamps before JSON parsing. Keep signature verification on exact raw bytes, but compute an idempotency hash from the canonical validated event fields (`id`, `type`, `order_id`, normalized decimal `amount`) so whitespace/key-order changes to an otherwise identical event count as the same event. Under a unique event-ID transaction, first valid event applies the payment effect and commits; the same ID plus same canonical hash returns the same success response without repeating effects; same ID plus different canonical hash returns conflict and never overwrites the original. Compare event amount to trusted order total under the approved currency policy before applying effects.
- **Recommended response contract (not established; approval required):** first valid and exact duplicate: HTTP `200` with `{"received":true}` after commit; invalid/missing signature or stale timestamp: `401 ProblemDetail`; malformed JSON, missing required fields, or unsupported event type: `400 ProblemDetail`; unknown order: `404 ProblemDetail` without recording the event; same ID with different canonical payload or amount mismatch: `409 ProblemDetail` without a payment effect; transient database/internal failure: `500 ProblemDetail`. Configure the provider to treat approved permanent `4xx` responses as terminal and retry transient `5xx`; verify its actual retry contract before enabling the endpoint.
- **External prerequisites:** payment provider configured with the exact signing format and webhook URL, secret `TOMATO_PAYMENT_WEBHOOK_SECRET` in deployment secret management, provider retry behavior, synchronized clocks, and an approved order-currency/amount comparison rule.
- **Decisions requiring your approval:** approve the 300-second tolerance and boundary/future-skew policy, canonical event-hash fields, duplicate/conflict semantics, every proposed status/body, unknown-order/amount-mismatch handling, and provider 4xx/5xx retry behavior. Until approved, preserve signature/idempotency guarantees but do not claim these HTTP semantics are established.

### External Setup Required Before Operational Use
- PostgreSQL credentials/URL for `TOMATO_DB_URL`, `TOMATO_DB_USERNAME`, and `TOMATO_DB_PASSWORD`, plus deployment-managed migrations and backups.
- Redis service for rider GEO and timestamp data (`TOMATO_REDIS_HOST`/`TOMATO_REDIS_PORT`); production authentication/TLS settings are not present in the current configuration and need deployment security review.
- A configured JWT issuer/JWKS and confirmed actor-provisioning capability; tokens must carry the confirmed `roles` array. The deployment must supply the issuer’s subject mapping and credentials without committing secrets.
- Restaurant principal provisioning and verification are blocked: no external identity-provider integration is approved or supplied. Before catalog operations can create/link a restaurant, obtain the provider name and integration method, provisioning route, subject and `RESTAURANT` role verification contract, disabled/deleted principal handling, required scopes/permissions, and failure behavior. Keep credentials in deployment-managed secrets; do not invent provider endpoints or enable dependent catalog operations.
- `TOMATO_PAYMENT_WEBHOOK_SECRET` containing the supplied deployment secret value via secret management, with rotation procedure and provider webhook configuration. The secret value is not a source/config default.
- An explicit decision and ingress policy for `TOMATO_EVAL_ACTORS_ENABLED`; keep disabled by default outside an isolated evaluation environment.
- A real approved catalog onboarding/import source, real restaurant/menu records, and owner-approved pricing/tax/quantity configuration. No sample values in this plan are seed records.
- An approved rider location producer (new endpoint or external integration) and dispatch trigger/retry policy. Redis alone does not produce location updates.
- PostgreSQL and Redis integration-test services (recommended Testcontainers if CI provides Docker; otherwise managed test instances). H2 alone cannot prove row-locking, `SKIP LOCKED`, or Redis GEO behavior.
- A payment gateway/provider that signs the established webhook and an approved status/error/retry/timestamp policy. Gemini/OpenAI credentials are only required in later support steps, not Step 2.

### Remaining Blockers and Approval Gates
- Step 2 plan approval and complete schema approval were separate prerequisites; both are now explicit, and the V1 core schema migration has been created. All remaining contract and external-provider gates below continue to apply.
- Several approved public contracts still have missing details: evaluation actor auth/status/count limits/atomicity; offer auth, empty/expired/duplicate/error behavior; admin order access; order-create error semantics and quantity values; expanded GET fields; webhook timestamp tolerance, responses, conflict/retry behavior. Keep each marked in the contract inventory as open until its recommended option is explicitly accepted.
- The Option B catalog API design and monetary representation/fail-closed pricing approach are approved. Catalog operations remain blocked because no identity-provider provisioning/verification API is approved; evaluation token issuance, rider location source, dispatch trigger/retry, payment attempt/refund lifecycle, exact fee/tax sources and values, and quantity limits remain external/product blockers. Do not mask them with mock services, seeded business data, assumed rates, fabricated live locations, or invented credentials.
- The owner has explicitly confirmed that no identity-provider provisioning API is approved or provided; restaurant principal creation/verification and dependent catalog operations remain blocked until the provider contract and local secret configuration are approved.
- Step 2 excludes support/AI. After each implementation slice, show files, schema/API changes, actual build/test results and limitations, then stop for the next explicit implementation approval.

### Components & File Structure
- Add `config` and `security` packages and domain packages under `src/main/java/com/tomato/` for actors/customers, restaurants, orders, payments, riders, dispatch, and tracking; use domain controllers/services/repositories/entities/DTOs as required by the captured contracts.
- Add `support/{controller,service,ai,tools,facade,entity,repository,dto}` and role-protected admin support operations. Keep tool adapters dependent only on `CustomerSupportFacade`.
- Add versioned Flyway migrations under `src/main/resources/db/migration/`, environment-backed settings in `src/main/resources/application.yaml`, and the framework/provider/OpenAPI dependencies in `pom.xml` as approved for each implementation step.

### Architecture
```mermaid
graph LR
C[Customer] --> API[Authenticated APIs]
API --> D[Domain Services]
D --> DB[PostgreSQL]
D --> O[Transactional Outbox]
O --> W[Dispatch Worker]
W --> R[Eligible Rider Matching]
R --> L[Redis Rider Locations]
R --> D
C --> S[Support API]
S --> A[AI Orchestrator]
A <--> P[Gemini or OpenAI]
A --> T[Allow-Listed Tools]
T --> F[Customer Support Facade]
F --> D
S --> SD[Support Persistence]
U[Support Agent or Admin] --> M[Role-Protected Admin API]
M --> SD
```

### Risks
- The contract inventory incorporates owner-supplied evaluation, rider-offer, order, webhook, and JWT role details. Keep status/body/auth/validation items explicitly labeled established, confirmed, proposed, or unresolved.
- Actor JWT issuance, catalog provisioning, pricing/tax source, offer/API response semantics, webhook tolerance/response/retry, and refund workflow can block operational behavior; never use fabricated domain data to hide those gaps.
- The approved core schema is implemented in V1; the PostgreSQL migration integration test remains unverified because its dedicated connection variables were not available to the test process. Do not add conditional tables or claim PostgreSQL validation until the isolated test completes successfully.
- Dispatch reliability, exactly 30-second expiry, 60-second freshness, concurrent assignment, webhook idempotency, external provider timeouts, and data minimization require real integration/race tests.

# Testing

### Validation Approach
Add contract, domain integration, security, and support workflow tests incrementally with each approved stage. Exercise real application services and persistence for commerce/operations behavior; test doubles are limited to external AI/payment-provider boundaries and must not replace business services with fabricated domain answers. Use PostgreSQL/Redis integration coverage (or equivalent real-service test infrastructure) for transaction, outbox, locking, freshness, and idempotency guarantees.

### Key Scenarios
- Test owner-established paths, request/response fields, role transitions, and idempotency from supplied contracts. Test proposed/unspecified status, body, auth, catalog, timestamp-tolerance, and retry behavior only after explicit approval; do not fabricate baseline fixtures.
- Verify every valid order transition in sequence and reject illegal transitions; verify nearest eligible rider choice, 30-second offer expiration, 60-second offline detection, durable dispatch retry, concurrent atomic assignment, and capacity limits.
- Verify raw-body HMAC-SHA256 validation, constant-time signature comparison, rejected invalid signatures, and no repeated effects for duplicate webhook events. Verify assignment/offer composite referential integrity, rider counter bounds, outbox leases/recovery, and admin audit records if that option is approved.
- Verify order/tracking/ETA, delay, restaurant/rider, payment/refund, history, general-question, ticket, and escalation responses come from actual domain services; missing/stale data is explicit. Test cancellation only if its business rule is separately approved.
- Verify support persistence/contextual follow-ups/multiple bounded tool calls, duplicate handling, customer ownership isolation, support-agent/admin roles, prompt injection, invalid tool arguments, and provider timeout/outage behavior. Cancellation confirmation/commit tests are conditional on an approved cancellation rule.
- Verify no AI response reports an operation successful before service commit; verify documented APIs and functional `/api/support/ask`.

# Delivery Steps

### ✓ Step 1: Establish application foundations and security
The existing Spring Boot shell starts with environment-backed infrastructure configuration and a tested stateless JWT security boundary; no business schema or business endpoint is added in this step.
- Modify `pom.xml` to add `spring-boot-starter-web`, `spring-boot-starter-security`, `spring-boot-starter-oauth2-resource-server`, `spring-boot-starter-validation`, `spring-boot-starter-data-jpa`, `spring-boot-starter-data-redis`, `flyway-core`, `flyway-database-postgresql`, the PostgreSQL runtime driver, and a Springdoc OpenAPI UI starter compatible with this Spring Boot version. Add `spring-security-test` and H2 in test scope; retain the existing Spring Boot and test dependencies.
- Modify `src/main/resources/application.yaml` with environment-backed PostgreSQL, Redis, Flyway, and JWT issuer settings. Do not add credentials or secret defaults to source control. The role-claim contract was later confirmed by the owner; implementing its converter/validation remains a separately gated Step 2 change.
- Add `src/main/java/com/tomato/config/SecurityConfig.java` for stateless bearer-token validation and default authentication requirements, exposing the customer/support-agent/admin authority boundary for subsequent APIs; add `src/main/java/com/tomato/config/ApiExceptionHandler.java` for consistent request-validation error responses.
- Add `src/test/resources/application-test.yaml` for an isolated H2 test datasource, update `src/test/java/com/tomato/TomatoApplicationTests.java` to use the test profile, and add `src/test/java/com/tomato/config/SecurityConfigTests.java` for unauthenticated rejection and authenticated JWT access using Spring Security test support.
- Database changes in this step: configure PostgreSQL and Flyway only; add no domain tables or migration because the domain schema is not yet established. API changes in this step: add no customer, support, or admin business routes and no token-issuance endpoint; verify only the security filter behavior with test-only requests. Report that there are no implemented API request/response examples for this step.
- Validate with `mvnw.cmd test` (including application-context and security tests) and a package/build check. Preserve `TomatoApplication` startup behavior and do not claim integrations with unavailable PostgreSQL/Redis services were exercised unless they were actually available.
- The owner has supplied the established `/api/eval/actors`, rider-offer, order, and payment-webhook contract clauses. Preserve them; obtain approval for the remaining proposed/unspecified response, auth, error, token-issuance, and retry details before implementing those behaviors.
- Step 1 was approved and completed with issuer-based JWT validation but without role-claim mapping or business APIs. The owner has since confirmed the `roles` claim contract; Step 2 must add and test that exact mapping, preserving issuer/signature/expiration checks. Step 2 is in progress.

### * Step 2: Implement approved real commerce, payment, rider, and dispatch workflows
The Step 2 plan and schema have both been approved. Step 2 is limited to genuine commerce/operations behavior; it excludes support/AI and preserves all established contracts. Each implementation slice remains subject to the approved plan/schema and the specific unresolved business/API/external setup gates listed above. Step 2 acceptance requires: no fabricated data; all available contracts remain compatible; exact five-state lifecycle; race-safe idempotency/assignment/capacity; raw-body webhook verification and durable event idempotency; 30-second offer expiry and 60-second offline rule; real PostgreSQL/Redis integration coverage; and explicit reporting of capabilities blocked by external setup.

#### Step 2A — Approved catalog source, persistence, and order creation
**Acceptance criteria:** the approved catalog source persists only owner-supplied records; unavailable/inactive restaurants and unavailable/wrong-restaurant menu items are rejected; order prices are server-derived and snapshotted; totals use only approved currency/pricing/quantity policy; same-key identical requests replay the stored result, changed payload conflicts, and concurrent requests create at most one order. If catalog or pricing approvals are not supplied, document order creation as blocked rather than implement fabricated defaults.

**Catalog source alternatives — Option B approved; other alternatives remain proposals:**
- **A. Restaurant-owned onboarding/menu APIs:** ADMIN onboards/assigns a restaurant to an authenticated RESTAURANT principal; that principal manages only its own menu. Proposed routes: `POST /api/admin/restaurants` with owner actor and name; `PATCH /api/admin/restaurants/{id}/active`; `POST/PATCH /api/restaurants/{id}/menu-items`; `PATCH /api/restaurants/{id}/menu-items/{itemId}/availability`; `GET /api/restaurants/{id}/menu`. Use `restaurant` and `menu_item`, adding owner linkage only after approval. Validate names/prices and item ownership; explicitly control active/available flags. Price edits affect future orders only because order lines snapshot names/prices. Proposed auth is ADMIN for onboarding and scoped RESTAURANT for owned-menu operations.
- **B. Admin-controlled catalog APIs (owner-approved):** ADMIN creates/activates catalog entries and manages all menus, while each restaurant record links to a pre-provisioned RESTAURANT actor identity; no separate owner/account model is added in this option. Use `restaurant` and `menu_item`. Validate names/prices and item-to-restaurant relationship; activate restaurants and items explicitly. Historical order snapshots remain unchanged. The ADMIN-only API contract is approved, but its provider integration and dependent operations remain blocked until the identity-provider provisioning/verification contract is approved and configured.
- **C. External catalog provider:** provider is authoritative for restaurant/menu IDs, names, prices, and availability. Requires an approved provider contract, credentials, synchronization/upsert and error policy; add external-ID/source metadata only if required. A scheduled or provider-triggered internal catalog sync is proposed; no public management API is needed unless the provider contract requires one. Price changes apply only to future orders. Service-to-service authorization and data mapping await provider details.
- **D. Owner-approved import dataset:** a restricted, auditable import job creates persistent records; requires an approved dataset and repeatable update source, with no public endpoint unless separately approved. It must not be a fabricated fixture masquerading as operational data. Use `restaurant`/`menu_item` and order snapshots; restrict import to an approved operator/deployment process and validate names, prices, ownership, activation, and availability before commit.

**Owner-approved internal API contract for Option B (identity-provider setup required):** `POST /api/admin/restaurants` `{issuer_subject,name}` verifies an externally provisioned RESTAURANT principal and returns `201 {id,name,active:false}`. `PATCH /api/admin/restaurants/{id}/active` `{active}` returns `200 {id,name,active}`. `POST /api/admin/restaurants/{id}/menu-items` `{name,unit_price,currency_code,available}` returns `201 {id,restaurant_id,name,unit_price,currency_code,available}`. `PATCH /api/admin/restaurants/{id}/menu-items/{itemId}` accepts `name` and/or `unit_price`; `PATCH /api/admin/restaurants/{id}/menu-items/{itemId}/availability` accepts `{available}`; both return the updated item with `200`. `GET /api/admin/restaurants/{id}/menu` returns `200 {restaurant_id,items:[{id,name,unit_price,currency_code,available}]}`. These are ADMIN-only routes with nonblank names, exact-decimal prices, explicit availability, issuer-subject verification, and centralized `ProblemDetail` errors; no currency values, tax rates, or fees are seeded or hardcoded. Do not implement/enable them until the required identity-provider provisioning and role-verification integration is approved and configured.
- `src/main/resources/db/migration/V1__create_commerce_operations_schema.sql` now contains the approved core tables (`actor_identity`, `customer`, `restaurant`, `menu_item`, `rider`, `order_record`, `order_item`, `payment_webhook_event`, `payment`, `rider_offer`, `rider_assignment`, `dispatch_outbox_event`, and `idempotency_record`). Keep `refund` out of V1 unless its actual provider/status workflow is also approved; include `admin_audit_event` only if selected instead of an existing approved audit sink. Add corresponding domain entities/repositories incrementally; the migration still needs a successful run against the isolated PostgreSQL test database.
- Implement the exact supplied `POST /api/orders` request, derive `customer_id` from the authenticated `CUSTOMER` principal, validate real active restaurant/menu records, delivery coordinates, non-empty lines, item ownership/availability, and positive quantities; calculate totals server-side as item subtotal plus approved delivery fee and tax, and persist immutable item/pricing snapshots. Discounts are excluded unless separately approved. Do not trust client-supplied identity/prices/taxes/fees/total.
- Propose an `OrderPricingService` consuming an owner-approved, versioned pricing policy for currency, delivery-fee calculation, tax basis/rates/source, and rounding; menu prices remain catalog-owned. Propose a `QuantityLimitPolicy` with explicit maximum per-line quantity, distinct lines, and total order quantity supplied by approved configuration with no guessed defaults. Exact values, source, and error mapping remain unresolved; do not enable operational order creation until the policy, limits, and catalog input are approved.
- Implement customer-scoped unique `(customer_id,idempotency_key)`, canonical SHA-256 request hash, transaction-safe result snapshot/replay, and same-key/different-payload conflict. Test concurrent duplicate creation against PostgreSQL; distinct keys create distinct orders.

#### Step 2B — Exact order lifecycle, evaluation actors, and JWT provisioning
**Acceptance criteria:** only the confirmed `roles` array maps to exact `ROLE_*` authorities; an actor principal resolves to a persisted domain actor; each allowed status transition and ownership boundary is tested; actor endpoint creates durable requested records and returns valid issuer-compatible tokens only under the approved exposure/provisioning policy. If issuer provisioning or actor endpoint behavior remains unresolved, do not claim actor token generation operational.
- Implement `POST /api/orders/{id}/status` with only RESTAURANT `PLACED→ACCEPTED→READY` and assigned RIDER `READY→PICKED_UP→DELIVERED`; CUSTOMER cannot update status. Implement `GET /api/orders/{id}` with mandatory `id,status,total`; expanded restaurant/item/timestamp fields remain optional proposals requiring confirmation. Preserve owner-scoped access and keep ADMIN policy separately audited/approved.
- Map the confirmed JWT `roles` array at `$.roles` to exact `ROLE_*` authorities for `CUSTOMER`, `RESTAURANT`, `RIDER`, `SUPPORT_AGENT`, `ADMIN`; reject missing/empty/malformed/unsupported values. The role contract is confirmed; external issuer actor provisioning/token issuance remains a prerequisite and there is no Tomato signing fallback.
- Implement persistent `POST /api/eval/actors` only with exact supplied field names/response arrays and separately approved auth, validation, status, failure-atomicity, and `near` policy. Proposed flag: `TOMATO_EVAL_ACTORS_ENABLED=false` by default. Proposed response behavior for owner review: enabled and successful `201` with the exact established response shape; disabled `404`; invalid request `400`; authorization `401/403` only if a protected mode is selected. Recommend unauthenticated access only while explicitly enabled in an isolated evaluation deployment; this is not established behavior.
- Use external issuer provisioning and token issuance only: it must create actors, assign the confirmed role, return issuer-signed tokens accepted by the configured Resource Server, and expose an approved cleanup/idempotency mechanism. If unavailable, block `/api/eval/actors` actor-token generation and request the issuer contract; do not implement application-issued tokens without separate explicit owner approval.
- Test each allowed/blocked lifecycle transition, order ownership by role, malformed role claims, actor counts/capacity persistence, feature-flag behavior, and token validation against the configured issuer.

#### Step 2C — Raw-body payment webhook and refund boundary
**Acceptance criteria:** the exact raw bytes and timestamp text are signed/verified before JSON processing; valid first delivery applies one transactional effect; same ID/same canonical event data never repeats it; same ID/different event data has no effect; invalid signatures have no business side effects; no secret/signature is logged. The recommended tolerance and HTTP responses in the dedicated decision section remain approval-gated; refunds remain out of implementation until a real lifecycle/provider contract exists.
- Add `Payment`, `PaymentWebhookEvent`, and `PaymentApplicationService`; implement `POST /api/payments/webhook` from the exact payload and `X-Signature` contract. Verify HMAC-SHA256 over `<t>.<raw body>` before parsing, use constant-time signature comparison, and source the supplied deployment secret through proposed `TOMATO_PAYMENT_WEBHOOK_SECRET` with no default.
- Insert unique payload event `id` and apply the payment effect in one PostgreSQL transaction; compare the stored canonical validated-event hash on duplicate IDs and never repeat effects. Signature verification still uses exact raw bytes. Never persist/log webhook secret/signature. Payment cardinality and amount/currency precision require approval.
- Success/error/duplicate response codes/bodies, timestamp tolerance, same-ID/conflicting-event behavior, unknown-type/order/amount behavior, and provider retry expectations remain unestablished. The dedicated decision section recommends exact statuses/bodies and replay policy; implement only after approval.
- `Refund` remains a conditional schema proposal only. Do not add a placeholder entity or claim refund capability without an authoritative real refund source, lifecycle, and operation contract.
- Test exact raw bytes and whitespace-sensitive signatures; also verify semantically identical canonical events with different JSON whitespace/key ordering deduplicate, while changed event fields with the same ID conflict without effects. Cover invalid/stale signatures, concurrent delivery, amount/order validation, and rollback; assert proposed HTTP responses only after approval.

#### Step 2D — Redis location, rider offers, and durable dispatch
**Acceptance criteria:** Redis holds latest location/time only; absent or `>=60s` stale locations are ineligible; nearest-rider selection is deterministic; offers become non-actionable at exactly `created_at + 30s`; concurrent acceptance cannot assign one order twice or exceed rider capacity; outbox work survives worker restart and is safely retried. The dispatch trigger, location producer and public offer edge responses must be approved before enabling the workflow.
- Add rider/offer/assignment/outbox services and the approved availability/location endpoints; rider clients ping every 5 seconds. Keep coordinates and server-observed timestamps in Redis GEO plus a timestamp record. A location age `>=60 seconds` is offline; reject missing, invalid, future, or stale data from matching.
- Recommended trigger is the committed restaurant transition `PLACED→ACCEPTED`; after approval, enqueue its durable outbox row in that same transaction. Claim due rows with PostgreSQL `FOR UPDATE SKIP LOCKED` plus a lease token; persist attempts/next availability, recover abandoned claims, retry transient failures with configured exponential backoff/jitter, and dead-letter/alert after configured exhaustion. Do not hardcode retry/deadline values or change order state on dispatch failure.
- Persist each offer with `expires_at=created_at+30 seconds`; expire at `now>=expires_at`; retain historical offers. Poll only valid pending offers. Offer GET field names remain exactly `offer_id` and `order_id`. Proposed rider contract for approval: require RIDER role and JWT subject matching `{id}`; `GET` returns `200 {"offers":[]}` when empty; accept has an empty body and returns `200 {"offer_id":"...","order_id":"..."}` only after commit. Proposed errors: `401` unauthenticated, `403` wrong rider, `404` absent rider/offer, `409` expired/accepted/capacity or assignment conflict; these statuses and duplicate-accept semantics are not established.
- On accept, lock order and rider consistently, recheck offer expiry/ownership and capacity, write assignment plus acceptance in one transaction, and respond only after commit. `UNIQUE(rider_assignment.order_id)` prevents duplicate order assignment. Count non-delivered assignments under rider-row lock for capacity; release-at-`DELIVERED` remains a proposal. Never add an `ASSIGNED` order state.
- Proposed `near` evaluation seeding: when enabled and approved, create evaluation riders active/available and initialize each Redis GEO point at the exact supplied coordinate with server-observed time through the outbox; do not create a location when absent. Seeded points still age out after 60 seconds and do not replace 5-second pings. Activation and partial-failure semantics require approval.
- Test real PostgreSQL assignment/outbox races and Redis freshness, 5-second ping handling, nearest eligible selection, exact 30-second expiry and 60-second offline boundary, capacity release at `DELIVERED`, worker restart/retry/dead-letter behavior, history retention, and approved API contracts.

#### Step 2 file boundaries and approval requirements
- Add proposed `order/service/OrderPricingService.java` and configuration-bound `order/service/QuantityLimitPolicy.java` once the approved values/source contract are defined; add tests for decimal precision, rounding, fee/tax policy, and boundary limits.
- Include `security/JwtRoleAuthoritiesConverter.java`, `actor/ActorIdentity.java` and its repository/resolver, plus domain entities/repositories for `Customer`, `Restaurant`, `MenuItem`, `Rider`, `Order`, `OrderItem`, `Payment`, `PaymentWebhookEvent`, `RiderOffer`, `RiderAssignment`, `DispatchOutboxEvent`, and `IdempotencyRecord`. `Refund` remains a schema-only proposal until a real workflow is approved.
- Proposed Step 2 files, all rooted under `src/main/java/com/tomato/` and gated by plan/schema/contract approval: modify `config/SecurityConfig.java` and `config/ApiExceptionHandler.java`; add `security/JwtRoleAuthoritiesConverter.java`; add `eval/controller/EvaluationActorsController.java`, `eval/service/EvaluationActorService.java`, `eval/service/ActorTokenIssuer.java`, and `eval/dto/CreateActorsRequest.java`, `ActorsResponse.java`, `ActorTokenDto.java`; add `customer/entity/Customer.java`, `customer/repository/CustomerRepository.java`, `customer/service/CustomerApplicationService.java`; add `restaurant/entity/Restaurant.java`, `restaurant/repository/RestaurantRepository.java`, `restaurant/service/RestaurantApplicationService.java`, `menu/entity/MenuItem.java`, `menu/repository/MenuItemRepository.java`, `menu/service/MenuCatalogService.java`, and approved catalog controller/DTOs; add `order/entity/Order.java`, `OrderStatus.java`, `OrderItem.java`, `IdempotencyRecord.java`, `order/repository/OrderRepository.java`, `OrderItemRepository.java`, `IdempotencyRecordRepository.java`, `order/service/OrderApplicationService.java`, `order/controller/OrderController.java`, and create/status/detail DTOs; add `payment/entity/Payment.java`, conditional `Refund.java`, `PaymentWebhookEvent.java`, `payment/repository/PaymentRepository.java`, `RefundRepository.java` only if approved, `PaymentWebhookEventRepository.java`, `payment/service/PaymentApplicationService.java`, and `payment/webhook/PaymentWebhookController.java`, `PaymentWebhookService.java`, `WebhookSignatureVerifier.java`, `PaymentWebhookProperties.java`, and webhook DTOs; add `rider/entity/Rider.java`, `RiderOffer.java`, `RiderAssignment.java`, corresponding repositories/application services; add `dispatch/entity/DispatchOutboxEvent.java`, its repository, `DispatchApplicationService.java`, `NearestRiderMatcher.java`, `OrderAssignmentService.java`, and `DispatchWorker.java`; add `tracking/TrackingApplicationService.java` and Redis-backed `RiderLocationService.java`. Exact controller/DTO names remain proposals where public semantics are unapproved.
- Proposed test files under `src/test/java/com/tomato/`: `contracts/EvaluationActorsContractTests.java`, `RiderOffersContractTests.java`, `OrderContractTests.java`, `PaymentWebhookContractTests.java`; unit tests for transitions, hashes/signatures and validators; PostgreSQL integration tests for schema, idempotency, outbox, webhook and assignment races; Redis integration tests for GEO/freshness. Add Testcontainers only if compatible with the project's Spring Boot BOM. No Step 3 support/AI files are added.
- Modify `pom.xml` only for approved test-service dependencies; modify `application.yaml` only for approved environment-backed settings. No credentials, guessed issuer/signing values, pricing defaults, or timestamp tolerance.
- Use real PostgreSQL integration tests for constraints/locking/idempotency and real Redis tests for GEO/freshness; H2-only tests cannot validate concurrency claims. Run `mvnw.cmd test` and `mvnw.cmd package` and report actual output.
- Preserve the five overall independently gated implementation steps. Before each approved step, present exact files, schema changes, APIs, dependencies, and tests; after implementation, report changed files/results/limitations/examples and stop. No Step 3–5 support/AI work in this step.

###   Step 3: Implement support persistence, conversations, tickets, and REST APIs
Customers can use the complete authenticated support API with durable owned conversations and tickets.
- Add `SupportConversation`, `SupportMessage`, `SupportTicket`, `SupportTicketMessage`, and `AIInteractionLog` persistence with Flyway foreign keys, appropriate indexes, and timestamps/status fields.
- Implement the exact routes: `POST /api/support/ask`; `POST/GET /api/support/conversations`; `GET /api/support/conversations/{id}`; `POST/GET /api/support/conversations/{id}/messages`; `POST/GET /api/support/tickets`; `GET /api/support/tickets/{id}`; `POST /api/support/tickets/{id}/messages`; and `POST /api/support/tickets/{id}/escalate`, using shared validated contracts where compatible with established behavior.
- Enforce customer ownership from JWT/security context for every customer route; preserve the `/api/support/ask` contract as a working direct entry point.
- Add API integration tests for persistence, ownership, authorization roles, duplicate requests, validation, and OpenAPI documentation.
- Before implementation, present exact files, migrations, APIs, dependencies, and tests; implement only after approval, report actual results, then wait for approval.

###   Step 4: Add provider orchestration and facade-only secure AI tools
Support conversations produce grounded natural-language responses using bounded, authorized tools and configurable providers.
- Implement `AIProvider`, Gemini/OpenAI providers, environment-only credentials, configured timeouts, safe error handling, and bounded multi-tool orchestration.
- Implement `CustomerSupportFacade` as the sole tool integration boundary; it authenticates ownership and delegates to domain application services, while AI code has no repository access.
- Add approved allow-listed adapters for `get_order_details`, `get_order_tracking`, `get_restaurant_details`, `get_rider_details`, `get_payment_status`, `get_refund_status`, `get_order_delay_reason`, `create_support_ticket`, `escalate_to_human`, and `get_customer_order_history`. Add `cancel_order` only if a compatible authoritative business rule is approved; require explicit confirmation and report success only after commit.
- Populate `AIInteractionLog` with tool requests/results, latency, and failures while excluding secrets and unauthorized data.
- Test provider failure, iteration limits, malformed arguments, injection attempts, tool authorization, stale/missing data, and non-fabrication guarantees. Cancellation commit/confirmation is tested only if a compatible business rule is separately approved.
- Before implementation, present exact files, migrations, APIs, dependencies, and tests; implement only after approval, report actual results, then wait for approval.

###   Step 5: Implement support administration and end-to-end hardening
Authorized staff can manage support outcomes, and the full Tomato-to-support workflow passes its contract and security checks.
- Add role-protected support-agent/admin operations for ticket status/priority/resolution, escalated conversations, unresolved issues, and AI interaction logs.
- Complete integration coverage across customer, support-agent, and admin authorization boundaries; verify ticket lifecycle, escalation, and confirmed-action behavior.
- Verify all required OpenAPI routes and rerun the full suite, including immutable legacy contract tests and dispatch/webhook reliability cases.
- Before implementation, present exact files, migrations, APIs, dependencies, and tests; implement only after approval, report actual results, then wait for approval.