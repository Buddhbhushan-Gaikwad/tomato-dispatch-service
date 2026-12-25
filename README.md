# Tomato Dispatch Service

A Spring Boot backend for food ordering and delivery operations. It provides APIs for customer accounts, restaurant menus, orders, rider dispatch and tracking, payments, and customer support.

## Features

- Customer registration and JWT-based authentication
- Restaurant and menu catalog endpoints
- Order creation with idempotency support
- Rider availability, location updates, dispatch, and delivery tracking
- Payment status and webhook endpoints
- Customer support and administrative audit APIs
- OpenAPI documentation with Swagger UI

## Requirements

- Java 21
- PostgreSQL
- Redis

The default local configuration uses PostgreSQL at `localhost:5432` with database `tomatoTest`, and Redis at `localhost:6379`. Configure the `TOMATO_DB_*`, `TOMATO_REDIS_*`, and `TOMATO_JWT_SECRET` environment variables for your environment. Use a unique JWT secret outside local development. Configure `TOMATO_PAYMENT_WEBHOOK_SECRET` for signed payment events; optional AI integration requires its provider API key.
The evaluation hooks are disabled unless `TOMATO_EVAL_ACTORS_ENABLED=true`.

## Database migrations

Hibernate remains responsible for ORM mapping, while Flyway owns schema creation and changes. On a new, empty database, Flyway applies the versioned SQL files in `src/main/resources/db/migration` before Hibernate validates the mappings. Do not use `ddl-auto=update`; Hibernate is configured with `ddl-auto=validate` so it reports mapping/schema mismatches without changing the database.

For a database that already contains the Hibernate-created tables, back it up and verify that its schema matches the current entities before the first Flyway startup. Baseline that existing schema at version `1` once (this records the existing schema; it does not run `V1` or alter application tables):

```powershell
$env:SPRING_FLYWAY_BASELINE_ON_MIGRATE = "true"
$env:SPRING_FLYWAY_BASELINE_VERSION = "1"
& (Join-Path $PWD 'mvnw.cmd') spring-boot:run
```

Flyway records the baseline before Hibernate validates the schema. If validation fails, do not serve traffic; resolve the mismatch against the backup before proceeding. After startup and validation succeed, stop the application and remove the temporary variables with `Remove-Item Env:SPRING_FLYWAY_BASELINE_ON_MIGRATE` and `Remove-Item Env:SPRING_FLYWAY_BASELINE_VERSION`. Do not enable automatic baselining permanently: it is intended only for the one-time adoption of an existing, verified schema. Fresh databases should run `V1` normally.

## Run locally

Create the `tomatoTest` PostgreSQL database and start PostgreSQL and Redis. In PowerShell, set any required environment values, then start the application:

```powershell
$env:TOMATO_DB_URL = "jdbc:postgresql://localhost:5432/tomatoTest"
$env:TOMATO_DB_USERNAME = "postgres"
$env:TOMATO_DB_PASSWORD = "your-local-database-password"
$env:TOMATO_JWT_SECRET = "replace-with-a-random-secret-at-least-32-characters"

.\mvnw.cmd spring-boot:run
```

OpenAPI/Swagger UI is available at [http://localhost:8080/docs](http://localhost:8080/docs).

## Deploy the API on Render

The root `Dockerfile` builds and runs the Spring Boot API as a Java 21 container. Connect the GitHub repository to Render as a **Web Service**, select **Docker** as the runtime, and use the repository's root `Dockerfile`. The application listens on Render's injected `PORT`; configure `/actuator/health` as the service health-check path. Swagger is available at `/docs` after deployment.

1. Push the deployment files to the repository's `main` branch, then create a Render Web Service from `Buddhbhushan-Gaikwad/tomato-dispatch-service` and select the `main` branch. Render builds and deploys the Docker image from the repository; you do not need to build or upload an image manually.
2. Provision PostgreSQL and Redis with TLS enabled. Use a new, empty PostgreSQL database for the first deployment so Flyway can create its schema; for a database that already contains the application tables, follow the one-time baseline guidance above.
3. Add the following values in the Render service's **Environment** settings. Use the actual provider values there; do not commit credentials or pass secrets as Docker build arguments.

   - `TOMATO_DB_URL`: PostgreSQL JDBC URL, for example `jdbc:postgresql://<database-host>:5432/<database-name>?sslmode=require`
   - `TOMATO_DB_USERNAME`: database username
   - `TOMATO_DB_PASSWORD`: database password
   - `TOMATO_REDIS_URL`: complete TLS connection URL in `rediss://default:<url-encoded-password>@<redis-host>:6379` format (not a Redis REST URL or token)
   - `TOMATO_JWT_SECRET`: a newly generated random secret of at least 32 characters
   - `TOMATO_JWT_ISSUER`: the exact public Render URL, such as `https://<your-service>.onrender.com`

   Render supplies `PORT` automatically; do not set it manually. Set `TOMATO_GEMINI_API_KEY` only if enabling AI support and `TOMATO_PAYMENT_WEBHOOK_SECRET` only when configuring signed payment webhooks. Keep evaluation actors disabled in production.
4. Set the Render health-check path to `/actuator/health`, deploy, and wait for Flyway and Hibernate schema validation to succeed. Verify `https://<your-service>.onrender.com/actuator/health` and open `https://<your-service>.onrender.com/docs`.

The `.env` file is ignored by Git and is not automatically read by Spring Boot. For a local Docker run, create your own `.env` from `.env.example`, update its database and Redis values, then use:

```powershell
docker build -t tomato-api .
docker run --rm --env-file .env -p 8080:8080 tomato-api
```

Do not use the example or local development secrets as production credentials. Generate production secrets and enter them directly in Render's Environment settings. The public deployment requires the database, Redis, and JWT values above.

## Restaurant and rider onboarding

Submit a rider application without authentication:

```json
{
  "name": "Asha Patil",
  "email": "asha@example.test",
  "password": "A-strong-local-password",
  "phone": "9876543210"
}
```

Send this to `POST /api/riders/applications`. The rider is created inactive with capacity `1`; after approval and login, the rider app should set availability with `PUT /api/riders/{id}/availability` (`{"available":true}`) and send current GPS coordinates to `/api/riders/{id}/location`.

Restaurant owners can submit `POST /api/restaurants/applications` with their email/password, owner name/phone, restaurant name/address, and pickup `latitude`/`longitude`. Both application endpoints return `PENDING`; login is disabled until an admin reviews them at `GET /api/admin/restaurant-applications` or `GET /api/admin/rider-applications` and approves using the existing `PATCH /api/admin/restaurants/{id}/active` or `PATCH /api/admin/riders/{id}/active` request body `{"active":true}`.

Restaurant pickup coordinates, the customer's delivery coordinates (provided with each order), and the rider's live GPS location are separate. Dispatch finds riders near the restaurant, and each offer includes both pickup and delivery locations. Riders should update their live location through `/api/riders/{id}/location`.

Orders can be cancelled by their customer or owning restaurant only while `PLACED` and unpaid, using `POST /api/orders/{id}/status` with `{"status":"CANCELLED"}`. Paid-order cancellation is rejected until refund processing is implemented.

## Evaluation hooks

When enabled with `TOMATO_EVAL_ACTORS_ENABLED=true`, `POST /api/eval/actors` accepts the brief's actor counts, `near` coordinates, and `rider_capacity`, and returns login tokens for generated actors. `GET /api/riders/{id}/offers` returns `offer_id` and `order_id` along with pickup/delivery details.

## AI customer support

Customers can ask `POST /api/support/ask` (alias: `POST /api/support/ai/chat`) with `{"message":"Where is my order?","orderId":123}`. The backend verifies that the order belongs to the authenticated customer, then provides the configured AI provider with that order's status, items, pickup and delivery locations, payment status, dispatch issue, and assigned rider's fresh GPS location when available. ETA is a clearly identified estimate based on straight-line distance, a configurable detour factor, and average speed; it is not traffic-aware. Rider GPS is considered fresh for 60 seconds by default.

The AI provider does not get unrestricted database access. Configure `TOMATO_GEMINI_API_KEY` for the default Gemini provider, or select/configure another supported provider. Support staff and admins can inspect the deterministic delay classification at `GET /api/support/ops/orders/{orderId}/delay`.

## Live order tracking

Customers can open `GET /api/orders/{orderId}/track` with `Accept: text/event-stream` and their customer bearer token. The server sends an initial `tracking` event, then status changes, rider-assignment events, and location/ETA updates as SSE events. Rider clients should ping `/api/riders/{id}/location` every 5 seconds; locations older than 60 seconds are treated as offline. Use a streaming HTTP client such as `fetch` when the client needs to set the `Authorization` header. The existing JSON snapshot remains available at `GET /api/orders/{orderId}/tracking`.

ETA is an estimate, not traffic-aware routing: by default the service uses a 25 km/h average speed, a 1.3 road-detour factor, and a 3-minute pickup buffer. These can be configured with `TOMATO_TRACKING_AVERAGE_SPEED_KMH`, `TOMATO_TRACKING_ROAD_DISTANCE_FACTOR`, and `TOMATO_TRACKING_PICKUP_BUFFER_MINUTES`.

## API examples

Register and log in through `/api/auth/register` and `/api/auth/login`. Use the returned access token as a bearer token for protected endpoints.

```powershell
Invoke-RestMethod http://localhost:8080/api/restaurants
Invoke-RestMethod http://localhost:8080/api/restaurants/1/menu
```

Create an order with an authorization token and an idempotency key:

```powershell
$headers = @{
    Authorization = "Bearer $token"
    "Idempotency-Key" = "demo-order-1"
}
$body = '{"restaurant_id":1,"delivery_address":"Latur","delivery_location":{"lat":18.412,"lng":76.566},"items":[{"menu_item_id":1,"quantity":2}]}'
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/orders `
    -Headers $headers -ContentType application/json -Body $body
```

## Tests

```powershell
.\mvnw.cmd test
```
