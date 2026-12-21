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

The default local configuration uses PostgreSQL at `localhost:5432` with database `tomatoTest`, and Redis at `localhost:6379`. Configure the `TOMATO_DB_*`, `TOMATO_REDIS_*`, and `TOMATO_JWT_SECRET` environment variables for your environment. Use a unique JWT secret outside local development. Optional payment and AI integrations require their respective secrets or API keys.

## Run locally

Create the `tomatoTest` PostgreSQL database and start PostgreSQL and Redis. In PowerShell, set any required environment values, then start the application:

```powershell
$env:TOMATO_DB_URL = "jdbc:postgresql://localhost:5432/tomatoTest"
$env:TOMATO_DB_USERNAME = "postgres"
$env:TOMATO_DB_PASSWORD = "your-local-database-password"
$env:TOMATO_JWT_SECRET = "replace-with-a-random-secret-at-least-32-characters"

.\mvnw.cmd spring-boot:run
```

Swagger UI is available at [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html).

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
$body = '{"restaurantId":1,"deliveryAddress":"Latur","deliveryLocation":{"lat":18.4088,"lng":76.5604},"items":[{"menuItemId":1,"quantity":2}]}'
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/orders `
    -Headers $headers -ContentType application/json -Body $body
```

## Tests

```powershell
.\mvnw.cmd test
```
