# Tomato Food Delivery Platform — System Architecture

## Scope and architectural baseline

This document describes the implementation in this repository, not a proposed production topology. Tomato is a **Spring Boot modular monolith**: one application and deployable backend, organized into Java packages under `com.tomato`. Modules call one another in-process; PostgreSQL and Redis are separate infrastructure dependencies. There is no message broker in the dispatch path.

The main package boundaries are `auth`, `restaurant`, `menu`, `order`, `rider`, `dispatch`, `payment`, `tracking`, `ai`, `support`, `admin`, `user`, and `config`. Controllers expose HTTP APIs; services/facades contain business logic; repositories and JPA entities provide persistence; DTOs define API payloads. Flyway owns schema creation and JPA is configured to validate it (`src/main/resources/application.yaml`).

## Project overview and problem statement

Tomato is a food-delivery backend that connects customers placing orders with restaurants preparing them and riders delivering them. It provides account and role management, restaurant applications and menus, order/payment state, rider assignment and location tracking, and customer support. The central engineering problem is coordinating these independently acting participants while preserving ownership, payment verification, durable order state, and safe dispatch retries.

This document describes behavior present in this repository rather than a proposed service decomposition. It does not imply a separate API gateway, message broker, payment processor, map service, or push-notification system where the source does not implement one.

## 1. High-level system architecture

![High-Level System Architecture](diagrams/high-level-system.svg)

The image summarizes the single Spring Boot deployment and its synchronous REST boundary, in-process domain modules, scheduled dispatch worker, PostgreSQL and Redis dependencies, signed payment callback, configured AI-provider calls, and customer SSE connection. It is a source-based rendering of the architecture below; no externally supplied diagram image files were present in the repository.

```mermaid
flowchart LR
  subgraph Clients["Client layer"]
    Customer[Customer app]
    Restaurant[Restaurant app]
    Rider[Delivery rider app]
    Staff[Admin / support agent]
  end

  subgraph Tomato["Tomato — one deployable Spring Boot modular monolith"]
    subgraph Edge["API and security layer"]
      Security["Spring Security<br/>stateless JWT bearer authentication<br/>role authorization"]
      Controllers["REST controllers<br/>auth, restaurant/menu, orders, riders,<br/>payments, tracking, support, admin"]
    end

    subgraph Modules["Application layer — in-process modules"]
      Auth["Auth / accounts"]
      Catalog["Restaurant + menu"]
      Orders["Order management"]
      Riders["Rider management<br/>availability + location API"]
      Dispatch["Dispatch<br/>offers + assignments"]
      Payments["Payment status + webhook"]
      Tracking["Tracking + ETA"]
      Support["AI support + support operations"]
      Admin["Admin + audit"]
    end

    subgraph Background["Asynchronous processing — still inside this application"]
      Outbox["PostgreSQL dispatch outbox<br/>DISPATCH_ORDER event"]
      Worker["DispatchWorker<br/>scheduled poll (default: 5 sec)"]
    end

    Stream["TrackingStreamService<br/>in-process SSE subscriber registry"]
    AiProvider["Configured AI provider HTTP client<br/>Gemini or OpenAI; key required"]
  end

  subgraph Integrations["Integration layer"]
    PaymentCaller["Signed payment webhook caller<br/>(provider/source not identified in code)"]
    SseEndpoint["SSE connection<br/>GET /api/orders/{id}/track"]
    Provider["Gemini or OpenAI API<br/>(external configured provider)"]
  end

  subgraph Data["Data layer"]
    PostgreSQL[("PostgreSQL<br/>durable relational application data")]
    Redis[("Redis<br/>rider GEO positions + freshness keys")]
  end

  Customer -->|"sync HTTP / JSON"| Security
  Restaurant -->|"sync HTTP / JSON"| Security
  Rider -->|"sync HTTP / JSON"| Security
  Staff -->|"sync HTTP / JSON"| Security
  Security --> Controllers

  Controllers --> Auth
  Controllers --> Catalog
  Controllers --> Orders
  Controllers --> Riders
  Controllers --> Payments
  Controllers --> Tracking
  Controllers --> Support
  Controllers --> Admin
  Orders -->|"in-process call"| Dispatch
  Riders -->|"in-process offer / assignment calls"| Dispatch
  Orders -->|"status / assignment events"| Stream
  Riders -->|"location / assignment events"| Stream
  Tracking --> Stream
  Support -->|"verified order context"| Orders
  Support -->|"payment repository lookup"| Payments
  Support -->|"assignment repository lookup"| Dispatch
  Support -->|"RiderLocationService lookup"| Riders
  Support --> AiProvider
  AiProvider -.->|"outbound HTTPS; configured provider + key"| Provider
  PaymentCaller -.->|"signed HTTP callback; public webhook route"| Security
  Stream -.->|"SSE event stream"| SseEndpoint
  SseEndpoint -.->|"tracking events"| Customer

  Auth ==>|"JPA read/write"| PostgreSQL
  Catalog ==>|"JPA read/write"| PostgreSQL
  Orders ==>|"JPA read/write"| PostgreSQL
  Riders ==>|"rider profile / availability"| PostgreSQL
  Dispatch ==>|"offers, assignments, history"| PostgreSQL
  Payments ==>|"payment + webhook event"| PostgreSQL
  Support ==>|"conversations, tickets, AI logs"| PostgreSQL
  Admin ==>|"admin audit / application data"| PostgreSQL
  Outbox ==>|"same PostgreSQL database"| PostgreSQL
  Worker -.->|"scheduled poll and locked outbox rows"| Outbox
  Worker -->|"nearest fresh rider lookup"| Redis
  Riders -->|"GEO update + last-seen TTL"| Redis
  Tracking -->|"fresh assigned rider position"| Redis
  Support -->|"fresh rider context"| Redis

  classDef infra fill:#f4f4f4,stroke:#555,stroke-width:1.5px;
  class PostgreSQL,Redis infra;
```

**Arrow legend:** normal arrows represent synchronous HTTP or in-process calls as labeled; dotted arrows represent callbacks, scheduled/background work, SSE, or event publication as labeled; thick arrows represent PostgreSQL reads/writes. Redis arrows are explicitly labeled with GEO/freshness operations. The diagram does not imply a gateway or queue that is absent from the source.

### Actor roles and authorization

| Role | Implemented responsibilities |
|---|---|
| `CUSTOMER` | Register and sign in, browse active restaurants/menus, create and view owned orders, request cancellation while eligible, track orders, and use AI support and support tickets. |
| `RESTAURANT` | After admin approval, manage its own profile, menu, and order queue; control whether it accepts new orders; advance its own paid orders through preparation; and request deactivation. Ownership is derived from the JWT subject. |
| `RIDER` | After admin approval, manage own availability and location, poll own dispatch offers, accept/reject offers, and update the status of assigned deliveries. Rider-ID routes check the authenticated subject against the requested rider. |
| `ADMIN` | Review restaurant/rider applications, activate or deactivate supported accounts, manage administrative restaurant/menu operations, review deactivation requests and support tickets, and view audit records. |
| `SUPPORT_AGENT` | Work tickets assigned to that agent, view support conversations, add staff-only internal notes, change ticket state, and inspect operational delay classifications. |

`SecurityConfig` makes the application stateless and requires authentication by default, while explicitly allowing login, customer registration, restaurant/rider applications, health/docs, and the payment webhook. `JwtRoleAuthoritiesConverter` validates the `roles` claim and maps supported roles to `ROLE_*` authorities; controller/method guards enforce role and record ownership where needed. A restaurant or rider application starts disabled with an applicant role and cannot use its role-protected APIs before approval.

### Major boxes and data ownership

| Box | Responsibility and evidence |
|---|---|
| REST controllers | HTTP boundary and request/response DTOs. Examples: `OrderController`, `RiderController`, `PaymentWebhookController`, `TrackingController`, `AiSupportController`. |
| Spring Security / JWT | Stateless OAuth2 resource-server JWT validation; roles from the `roles` claim become `ROLE_*` authorities. Login issues HS256 JWTs. Public routes include login/register, applications, health/docs, and the payment webhook; the webhook performs its own signature checks. Evidence: `SecurityConfig`, `JwtConfig`, `JwtRoleAuthoritiesConverter`, `AuthService`. |
| Auth / accounts | Customer registration and login, BCrypt password hashing, JWT creation; account provisioning is also used for restaurant/rider applications. Evidence: `AuthService`, `AccountProvisioningService`, `AccountCredential`, `ActorIdentity`. |
| Restaurant + menu | Restaurant catalog/application and menu reads; restaurant pickup coordinates are persisted with the restaurant, and menu items belong to a restaurant. Evidence: `RestaurantController`, `RestaurantApplicationController`, `MenuController`, `Restaurant`, `MenuItem`. |
| Order management | Validates ownership, menu availability, quantities, location, pricing and idempotency; persists order, line snapshots and status transitions. Evidence: `OrderController`, `OrderService`, `OrderRecord`, `OrderItem`, `IdempotencyRecord`. |
| Rider management | Rider profile, availability, GPS update, offer listing and accept/reject APIs. Availability, active count, capacity and active status are PostgreSQL rider state; GPS is in Redis. Evidence: `RiderController`, `RiderLocationService`, `Rider`. |
| Dispatch | Scheduled worker polls the PostgreSQL outbox, looks for nearby fresh riders, creates expiring offers and records assignments/history/exceptions. This is background work in the same application, not work done during order creation. Evidence: `DispatchWorker`, `DispatchOutboxEvent`, `RiderOffer`, `RiderAssignment`. |
| Payment | Receives signed `payment.succeeded` events and serves customer payment status. No payment initiation endpoint/provider client is present. Evidence: `PaymentWebhookController`, `PaymentStatusController`, `Payment`, `PaymentWebhookEvent`. |
| Tracking + ETA | Authenticated tracking snapshot and SSE endpoints; reads order/assignment from PostgreSQL and fresh rider position from Redis. ETA uses straight-line distance with configured speed/detour/buffer factors. Evidence: `TrackingController`, `TrackingStreamService`, `EtaEstimator`. |
| AI support + operations | Customer AI chat can attach verified order context; deterministic delay classification is also exposed to support/admin. Conventional conversations and tickets are persisted separately. Evidence: `AiSupportController`, `CustomerSupportFacade`, `ConfiguredAiProvider`, `DelayReasonClassifier`, `SupportOpsController`, `SupportController`. |
| Admin + audit | Admin application review and audit operations. Evidence: `AdminController`, `AdminAuditController`, `AdminAuditService`, `AdminAuditLog`. |
| PostgreSQL | Persistent identities/credentials, customers, restaurants, menu items, orders/items/idempotency, payment events/payments, rider profiles, dispatch outbox/offers/assignments/history/exceptions, support conversations/tickets/messages, AI interaction logs and admin audit data. The authoritative schema is `src/main/resources/db/migration/V1__create_initial_schema.sql`; Hibernate uses `ddl-auto: validate`. |
| Redis | Latest rider position in GEO set `tomato:riders:geo` and last-seen timestamp at `tomato:rider:last-seen:{riderId}` with a configurable TTL (60 seconds by default). Old GEO members can remain, but selection rejects them if their freshness key is absent/expired. Redis is not the source of rider availability/capacity. Evidence: `RiderLocationService`, `application.yaml`. |

## 2. Intelligent dispatch flow

![Intelligent Dispatch Workflow](diagrams/intelligent-dispatch.svg)

The workflow starts only when a restaurant marks an order `READY`. A PostgreSQL outbox row commits with that transition; a scheduled worker later selects candidates and creates a short-lived offer that a rider client discovers by polling. The image emphasizes the database-backed retry boundary and the fact that rider acceptance is revalidated before assignment.

```mermaid
sequenceDiagram
  autonumber
  actor Customer
  participant API as Order REST API / OrderService
  participant DB as PostgreSQL
  actor Restaurant
  participant Worker as DispatchWorker (scheduled)
  participant GEO as Redis GEO / freshness
  actor Rider
  participant RiderAPI as Rider REST API
  actor PaymentSender as Payment event sender (unspecified)
  participant PaymentHook as PaymentWebhookController

  Customer->>API: POST /api/orders + Idempotency-Key
  API->>DB: Save PLACED order, item snapshots, idempotency record
  DB-->>API: Commit
  API-->>Customer: Created order response
  Note over Customer,Worker: No dispatch work runs in this order-creation request.

  PaymentSender->>PaymentHook: POST /api/payments/webhook (signed payment.succeeded)
  PaymentHook->>DB: Verify HMAC/timestamp; persist event + SUCCEEDED payment
  DB-->>PaymentHook: Commit
  PaymentHook-->>PaymentSender: Processed / duplicate response
  Restaurant->>API: Transition order to ACCEPTED
  API->>DB: Require latest payment status = SUCCEEDED
  Note over API,DB: Acceptance is rejected until payment has succeeded.

  Restaurant->>API: Mark order READY
  API->>DB: In one transaction: set READY + insert DISPATCH_ORDER outbox row
  DB-->>API: Commit
  API-->>Restaurant: Status response

  loop Scheduled poll (default 5 seconds; up to 20 due rows per poll)
    Worker->>DB: Select due, unprocessed outbox rows (pessimistic row lock)
    Worker->>DB: Confirm order is READY and has no assignment
    Worker->>GEO: Nearby riders around restaurant (default radius 20 km)
    GEO-->>Worker: Nearby positions nearest-first (up to 100 GEO results)
    Worker->>DB: Check each rider active, available, below capacity, not already offered
    alt Eligible rider found
      Worker->>DB: Save rider offer (30-second expiry); schedule next attempt at expiry
      Rider->>RiderAPI: GET /api/riders/{id}/offers (client polls; no push delivery)
      RiderAPI->>DB: Read pending, unexpired rider offers
      DB-->>RiderAPI: Offer details with pickup + delivery locations
      RiderAPI-->>Rider: Display available offer
      alt Rider accepts before expiry
        Rider->>RiderAPI: POST /api/riders/{id}/offers/{offerId}/accept
        RiderAPI->>DB: Lock order/rider/offer; revalidate READY, offer, freshness, availability, capacity
        RiderAPI->>DB: Save assignment; increment active count; mark outbox processed
        Note over RiderAPI,DB: Unique order assignment prevents duplicate assignment; invalid/stale acceptance is rejected.
      else Rider rejects or offer expires
        Rider->>RiderAPI: POST /api/riders/{id}/offers/{offerId}/reject (if rejecting)
        RiderAPI->>DB: Mark rejected and make outbox immediately due
        Note over Worker,DB: On expiry, the worker expires the offer and retries; a rider already offered for this order is skipped.
      end
    else No eligible fresh rider
      Worker->>DB: Retry outbox with bounded delay; increment attempts
      Note over Worker,DB: Missing pickup coordinates retry after 30 seconds; retries eventually dead-letter at 12 attempts.
    end
  end

  Rider->>RiderAPI: POST /api/orders/{id}/status: PICKED_UP, then DELIVERED
  RiderAPI->>DB: Validate assignment and apply allowed order transition
```

**Implementation details:** The outbox row is created only on the restaurant’s `READY` transition, in the same `@Transactional` operation that changes the order state (`OrderService.transition`). The worker is `@Scheduled` and queries due rows from the same PostgreSQL database (`DispatchOutboxEventRepository.findDue`); there is no Kafka, RabbitMQ, Redis queue, or independent dispatch service. The default polling interval is 5 seconds and the selected batch is 20. The default search radius is 20 km. Redis filters out locations older than the freshness limit (60 seconds by default); PostgreSQL then supplies active/available/capacity state and prior-offer checks. Offers expire after 30 seconds. When no rider is eligible, the worker backs off (5–40 seconds under the current expression) and dead-letters after 12 attempts. Rider rejection immediately requeues the event; expiration is observed by the next worker poll.

Acceptance locks and validates the order, rider and offer, checks that the offer is pending/not expired, the order is still `READY`, the rider remains active/available/fresh and under capacity, and no assignment exists. `rider_assignment.order_id` is unique. An offline/unavailable/stale assignment before pickup is released and requeued by the worker; an offline rider after pickup is recorded as a dispatch exception rather than silently reassigned.

## 3. Rider location and real-time tracking

![Rider Location and Customer Tracking](diagrams/rider-location-tracking.svg)

Rider GPS updates are authenticated API writes to Redis GEO plus a separate expiring last-seen key. Tracking reads the order/assignment from PostgreSQL, uses only a fresh Redis position for location and ETA, and can return either a snapshot or an in-process SSE stream.

```mermaid
flowchart LR
  Rider["Rider app"]
  Customer["Customer app"]
  RiderAPI["RiderController<br/>JWT role + rider ownership + coordinate validation"]
  Location["RiderLocationService"]
  Redis["Redis GEO + freshness key"]
  DB[("PostgreSQL<br/>orders + rider assignments + rider profile")]
  ETA["EtaEstimator<br/>Haversine + configured detour/speed/buffer"]
  TrackingAPI["TrackingController<br/>authorization + tracking snapshot"]
  Stream["TrackingStreamService<br/>in-memory per-process SseEmitter registry"]

  Rider -->|"POST/PUT /api/riders/{id}/location<br/>sync HTTP; GPS update is independent of order creation"| RiderAPI
  RiderAPI -->|"validate ownership and lat/lng"| Location
  Location -->|"GEO add/update position"| Redis
  Location -->|"write last-seen timestamp; TTL 60 sec default"| Redis
  RiderAPI -->|"find this rider's assigned READY/PICKED_UP orders"| DB
  RiderAPI -->|"estimate for each active tracked assignment"| ETA
  RiderAPI -->|"publish location + ETA event"| Stream
  ETA -->|"event payload"| Stream

  Customer -->|"GET /api/orders/{id}/tracking<br/>snapshot request / polling"| TrackingAPI
  TrackingAPI -->|"read order + assignment"| DB
  TrackingAPI -->|"read current position only if fresh"| Redis
  TrackingAPI --> ETA
  TrackingAPI -->|"JSON snapshot response"| Customer

  Customer -->|"GET /api/orders/{id}/track<br/>Accept: text/event-stream"| TrackingAPI
  TrackingAPI -->|"initial snapshot + subscribe emitter"| Stream
  OrderEvents["OrderService / RiderController<br/>status + assignment transitions"]
  OrderEvents -.->|"status and rider-assigned events after commit"| Stream
  Stream -.->|"SSE events: initial tracking, status, rider-assigned, location/ETA"| Customer

  Worker["DispatchWorker"]
  Worker -->|"nearby lookup excludes stale locations"| Redis
```

**Polling vs streaming:** `GET /api/orders/{id}/tracking` returns a current JSON snapshot and can be polled by a client. `GET /api/orders/{id}/track` creates an `SseEmitter`, sends an initial snapshot, then sends events when status/assignment or rider location changes; it is not a polling endpoint. The SSE event name is `tracking`, with the payload carrying the event type. Rider location updates publish location/ETA events for assigned orders in `READY` or `PICKED_UP`; status and assignment events are published after transaction commit. The controller authorizes the customer who owns the order, its restaurant, the assigned rider, or an admin.

The ETA is a heuristic, not routing: it uses Haversine straight-line distance, a default 1.3 road-distance multiplier, 25 km/h average speed and a 3-minute pickup buffer. No traffic, map, or external routing integration is present. A client needing a bearer header for SSE can use a streaming fetch client, as documented in `README.md`.

## 4. Payment and AI support behavior

### Payment webhook

`POST /api/payments/webhook` is a public Spring Security route, but the controller requires a configured secret and validates the `X-Signature` `t=...,v1=...` parts. It checks the timestamp against a configurable tolerance (300 seconds by default), verifies HMAC-SHA256 over `<timestamp>.<raw request body>` using a constant-time comparison, and accepts only `payment.succeeded` events with valid order ID and amount. `PaymentWebhookEvent` stores the event ID and canonical data hash; identical replay is returned as duplicate, while reuse of an ID with different canonical data conflicts. The webhook and `Payment` row are written transactionally to PostgreSQL.

Payment success does **not** change order status or enqueue dispatch. Restaurant acceptance is blocked until a `SUCCEEDED` payment exists; the restaurant then advances the order to `ACCEPTED`. The repository does not identify a payment provider or implement checkout initiation, refunds, or failed-payment events.

### Customer support tickets and support operations

The conventional support API persists customer conversations and messages, tickets and ticket messages. Customers create and read their own conversations/tickets; staff can access conversations, while agents are limited to tickets assigned to their actor identity and admins can review all tickets. Internal ticket notes are filtered from customer responses. Tickets can be `OPEN`, `IN_PROGRESS`, `ESCALATED`, or `RESOLVED`; the service validates state transitions, and admin assignment/status changes are audit logged. Ticket assignment requires an enabled `SUPPORT_AGENT` account. These workflows are separate from the AI chat endpoint.

### AI customer support and delay classification

`POST /api/support/ask` (also `/api/support/ai/chat`) requires a customer JWT. If the request includes `orderId`, `CustomerSupportFacade` verifies the customer-owned order and assembles server-side context from the order service, payment record, assignment, fresh Redis rider position, dispatch exception and ETA. The context is included in a system prompt; the model does not receive unrestricted database access or invoke backend tools. `ConfiguredAiProvider` makes direct HTTP calls to Gemini or OpenAI, selected by configuration and requiring the matching API key. The question/answer conversation and AI interaction outcome are logged in PostgreSQL.

Delay classification is deterministic code in `DelayReasonClassifier`, not a model inference. Support agents/admins can read it through `/api/support/ops/orders/{orderId}/delay`. This summarizes payment, order status, assignment, fresh location and dispatch exception into a reason code and explanation.

## 5. Order lifecycle, end to end

1. **Customer → order:** An authenticated customer calls `POST /api/orders` with an `Idempotency-Key`. `OrderService` validates the active restaurant, delivery coordinates, available menu items and quantities; it snapshots item names/prices and computes totals. PostgreSQL stores the `PLACED` `OrderRecord`, `OrderItem` rows and idempotency response in one transaction. This step does not trigger dispatch.
2. **Payment:** A signed `payment.succeeded` webhook stores the verified event and payment against that order. Payment status is separately readable through `GET /api/payments/orders/{orderId}`. The webhook caller/provider is not identified by the repository.
3. **Restaurant accepts and prepares:** The restaurant reads its queue and transitions `PLACED → ACCEPTED` only after successful payment. Through the owner-scoped endpoint `PATCH /api/restaurant/me/orders/{orderId}/status`, it later transitions `ACCEPTED → READY`. The generic order status endpoint also exists at `POST /api/orders/{id}/status` and applies the same service-level transition and ownership rules.
4. **READY → dispatch:** The `READY` status and `DISPATCH_ORDER` outbox row commit together. The scheduled worker processes that row after the HTTP request has returned; it searches fresh nearby Redis GEO positions and uses PostgreSQL rider eligibility/capacity state.
5. **Offer → rider acceptance:** Eligible riders discover offers by polling `GET /api/riders/{id}/offers`. An acceptance is revalidated under database locks and creates a single assignment; rejection/expiry causes another candidate attempt according to outbox retries.
6. **Pickup → delivery:** Only the assigned rider can transition `READY → PICKED_UP → DELIVERED`. These status transitions are explicit rider API actions, not inferred from GPS/geofencing. Delivery decrements the rider’s active assignment count.
7. **Tracking:** The customer can fetch a JSON tracking snapshot or open the SSE stream. Rider GPS updates independently through `/api/riders/{id}/location`, update Redis and produce tracking location/ETA events for assigned in-progress orders. Status and assignment events also reach active SSE subscribers.

Allowed normal status transitions are `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`. Cancellation is allowed only from `PLACED`, by the owning customer or restaurant, and only while unpaid. Paid-order refunds are not implemented.

### Request errors, idempotency, and concurrency

`ApiExceptionHandler` maps request validation failures, not-found exceptions, conflicts, illegal arguments, and access denials to Spring `ProblemDetail` responses with the corresponding `400`, `404`, `409`, or `403` status. Authentication and other framework-handled failures follow Spring Security behavior; not every exception type is rewritten by the application advice. Order creation requires a customer-scoped `Idempotency-Key`; it stores a SHA-256 request fingerprint and response snapshot. A retry with the same key and payload reuses the saved outcome, while reusing the key with a different payload conflicts.

State-changing order, restaurant, rider, offer, and deactivation operations use transactional service methods and database locks where concurrent updates would otherwise race. The dispatch worker claims due outbox rows under row locks; rider acceptance locks and rechecks the order, rider, and offer. Database uniqueness additionally prevents duplicate idempotency keys per customer, duplicate payment webhook event IDs, multiple assignments for one order, and multiple assignment records consuming the same offer. Redis GPS state is outside the PostgreSQL transaction and deliberately treated as freshness-bounded, ephemeral data.

## 6. Persistence model and database migrations

![Database / Entity Relationship Diagram](diagrams/database-erd.svg)

The ER diagram highlights the principal foreign-key and ownership relationships in the Flyway schema; it is not intended as a column-by-column schema listing. `ActorIdentity` is the shared identity referenced by account credentials and the customer, restaurant, and rider profiles. Restaurants own menu items; customers own orders and support records; orders contain item snapshots and connect to payments, idempotency records, dispatch outbox events, offers, assignments, history, and dispatch exceptions. Conversations connect to conversation messages, support tickets and AI interaction logs; tickets connect to ticket messages and optional assigned/escalating staff actors. Admin audit rows point to their actor.

Flyway applies `V1__create_initial_schema.sql` and `V2__restaurant_self_service.sql`; V2 adds `restaurant.accepting_orders`, the menu-item `deleted` flag, and restaurant deactivation request data. Spring Data JPA maps these tables, with `spring.jpa.hibernate.ddl-auto=validate` so Hibernate checks rather than creates or mutates the schema. `open-in-view` is disabled.

## 7. Deployment architecture and configuration

The repository builds one executable Spring Boot application. The root `Dockerfile` uses a Temurin 21 JDK build stage and a smaller Temurin 21 JRE runtime stage, runs the jar as the unprivileged user `10001`, and exposes port `8080`. PostgreSQL and Redis are external runtime dependencies configured by `TOMATO_DB_URL`, `TOMATO_DB_USERNAME`, `TOMATO_DB_PASSWORD`, and `TOMATO_REDIS_URL` (or Redis host/port). The service port is controlled by `PORT`/`SERVER_PORT`.

Relevant configuration includes `TOMATO_JWT_SECRET`, `TOMATO_JWT_ISSUER`, and `TOMATO_JWT_EXPIRY_MINUTES`; `TOMATO_PAYMENT_WEBHOOK_SECRET` and `TOMATO_PAYMENT_TIMESTAMP_TOLERANCE_SECONDS`; `TOMATO_DELIVERY_FEE` and `TOMATO_TAX_RATE`; `TOMATO_DISPATCH_POLL_MS` (5,000 ms default) and the `tomato.dispatch.maximum-radius-km` property (20 km default); the `tomato.location.freshness-seconds` property (60 seconds default); `TOMATO_TRACKING_AVERAGE_SPEED_KMH`, `TOMATO_TRACKING_ROAD_DISTANCE_FACTOR`, and `TOMATO_TRACKING_PICKUP_BUFFER_MINUTES`; plus `TOMATO_AI_PROVIDER`, `TOMATO_AI_MODEL`, `TOMATO_GEMINI_API_KEY`, and `TOMATO_OPENAI_API_KEY`. The local YAML contains development defaults, some intentionally empty or example-only. A production deployment must provide strong private secrets and real service URLs through its secret/configuration mechanism rather than using local defaults. No particular cloud host, replica count, ingress, managed database, TLS termination, or production topology is declared by the repository.

## 8. Architecture decisions and responsible code

| Decision visible in the implementation | Responsible code |
|---|---|
| Domain packages share one Spring Boot application and call each other in-process. | `TomatoApplication`; package tree `com.tomato.*`; module controllers/services/facades. |
| Stateless JWT authentication with role-based authorization; HS256 signing and BCrypt credentials. | `SecurityConfig`, `JwtConfig`, `AuthService`, `JwtRoleAuthoritiesConverter`. |
| PostgreSQL is the source of truth for durable business records; Flyway migrations define schema, Hibernate validates. | `application.yaml`; `db/migration/V1__create_initial_schema.sql`; entity/repository packages. |
| Order-create retries are idempotent and request-key reuse with a different payload is rejected. | `OrderService.create`, `IdempotencyRecord`, `IdempotencyRecordRepository`. |
| Dispatch work is decoupled from HTTP by a PostgreSQL outbox and scheduled polling. | `OrderService.transition`, `DispatchOutboxEvent`, `DispatchOutboxEventRepository`, `DispatchWorker`, `SchedulingConfig`. |
| Redis GEO is used for rider proximity, while freshness has a separate expiring timestamp key and availability/capacity remain relational. | `RiderLocationService`, `RiderController`, `Rider`, `DispatchWorker`. |
| One rider assignment per order is enforced in code and by a unique database constraint; acceptance checks current state before assignment. | `RiderController.accept`, `RiderAssignment`, `RiderAssignmentRepository`. |
| Payment callback authenticity, replay handling and payment persistence are enforced at the webhook boundary. | `PaymentWebhookController`, `PaymentWebhookEvent`, `Payment`. |
| Tracking offers both snapshot reads and event-driven SSE, with local in-memory subscriptions. | `TrackingController`, `TrackingStreamService`, `RiderController`, `OrderService`. |
| ETA and delay classification are deterministic heuristics; AI receives only the verified context assembled by the backend. | `EtaEstimator`, `DelayReasonClassifier`, `CustomerSupportFacade`, `AiSupportController`. |

## 9. Postman collection: safe setup and execution

The repository includes `Tomato_Multi_Account.postman_collection.json` and `Tomato.postman_environment.json`. Import both into Postman and select the environment. The collection folders are ordered `01`–`12`: onboarding and approvals, admin, restaurant, rider, customer, order creation, dispatch/payment, tracking and delivery, AI support, ticket support, then optional restaurant state/soft-delete checks. The collection is based on the controller routes and DTOs; AI, SSE, deactivation, and test writes are opt-in.

Use only a disposable local or non-production backend and database. Before setting `REGISTRATION_EMAILS_VERIFIED=true`, have an authorized operator make a **read-only** check that all seven configured restaurant/rider/customer registration emails are unique and unused. There is no API in this project that performs that preflight. One example query (replace all seven placeholders with the configured emails) is:

```sql
SELECT i.id, i.subject, c.username, c.role, c.enabled
FROM actor_identity i
LEFT JOIN account_credential c ON c.id = i.id
WHERE lower(i.subject) IN (
    lower('restaurant-01@example.test'), lower('restaurant-02@example.test'),
    lower('restaurant-03@example.test'), lower('rider-01@example.test'),
    lower('rider-02@example.test'), lower('customer-01@example.test'),
    lower('customer-02@example.test')
)
OR lower(c.username) IN (
    lower('restaurant-01@example.test'), lower('restaurant-02@example.test'),
    lower('restaurant-03@example.test'), lower('rider-01@example.test'),
    lower('rider-02@example.test'), lower('customer-01@example.test'),
    lower('customer-02@example.test')
);
```

The query must return no row for any proposed new address. The collection blocks the excluded seeded restaurant/rider emails and rejects duplicate addresses within the configured account set; it does not check the database itself. Restaurant/rider application passwords must satisfy the API's 12–200 character limit, and customer passwords the 8–72 character limit. Keep `ENABLE_TEST_WRITES=false` until the addresses and test environment are verified, then enable it only for the disposable test run. Never enable it against production. The Admin folder only logs in with the existing Admin credentials; it does not register, reset, rotate, or alter that account. Existing pending applicant accounts are not automatically approved or changed.

Existing accounts may be marked `EXISTING_ACTIVE` and used for read-only inspection; fill their known IDs and credentials locally. Current-run flags intentionally prevent their profiles, menus, orders, locations, conversations, or tickets from being changed. For the full onboarding/food-delivery workflow, use fresh, unique test accounts and allow the collection to capture their IDs and separate JWTs. The signed payment example needs the same non-production webhook secret in the environment and backend configuration; it signs the resolved raw request body. Blank secret values in the committed environment are placeholders, not credentials.

For Collection Runner, preserve the listed folder order and set the request delay to `1000 ms`. The rider-offer read is repeated at most ten times for the asynchronous dispatch worker; the `Rider 01 — wait for Order 01 dispatch offer` request fails its assertion if the offer does not arrive in that window. AI calls require the application-side provider and API key; SSE is long-lived and should be opened manually rather than included in a normal Runner run. The optional folder 12 can test restaurant close/reopen with `ENABLE_RESTAURANT_STATUS_TESTS=true`; menu soft deletion requires `ENABLE_DESTRUCTIVE_TESTS=true`, uses Restaurant 03's unused sample item, and asserts it disappears from the owner and customer menus. Both flags default to false, require `ENABLE_TEST_WRITES=true`, and are gated on new accounts/orders from this run. Restaurant deactivation is a separate post-workflow opt-in using `ENABLE_DEACTIVATION_TESTS=true`; approval disables that test restaurant's login, so do not include it in the main run. No live Postman requests were run while preparing these files.

## 10. Limitations and future improvements

- **Payments:** A signed webhook receiver and status query exist, but no checkout/payment-initiation client or provider integration is identified in the code. Only `payment.succeeded` is processed; refunds and payment-failure workflows are absent. The webhook sender is unspecified.
- **Dispatch delivery:** Rider offers are exposed through a GET API for client polling; no push notification or external queue is implemented. The worker is a scheduled task inside the application and polls PostgreSQL. Multi-instance scheduling/deployment behavior is not established by this source inspection.
- **SSE scaling:** Subscriber registries are JVM-local `SseEmitter` sets. Redis Pub/Sub, a broker, or cross-instance event fan-out is not implemented, so delivery to subscribers connected to another application instance is not established.
- **ETA:** Estimates are straight-line-derived approximations, not road-network/traffic ETAs; no map or route provider is called.
- **AI:** Gemini/OpenAI calls are implemented, but runtime success depends on provider selection, credentials and network access. No AI function/tool calling or autonomous order actions are implemented. The delay reason classifier is deterministic.
- **Runtime verification:** This is a source-based architecture description. External payment delivery, live provider credentials, deployment topology, and cross-instance behavior are not verified here.

Potential follow-up work, if product requirements call for it, includes integrating a named payment provider and checkout/refund lifecycle; publishing offers through push delivery; sharing dispatch scheduling and SSE events across application replicas; using a routing/traffic service for ETA; adding delivery geo-fencing and customer profile/address APIs; and defining operational health, metrics, tracing, retention, and deployment scaling policies. These are improvements, not claims about current functionality.