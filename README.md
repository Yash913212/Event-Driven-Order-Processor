# Event-Driven Order Processor

Backend microservice that consumes `order.placed` events from RabbitMQ, updates order state in MySQL, and publishes `order.processed` events.

Tech stack: Java 21, Spring Boot 3.3.x, RabbitMQ, MySQL, Docker Compose

Architecture

- Exchange: `order.events` (topic)
- Queue: `order.placed.queue` → `order.placed` routing key
- DLQ: `order.dlq` via `dlx.order.events`
- Idempotent processing by `orderId`
- Manual ACK/NACK with retry (max 3) and DLQ routing

Event schemas

OrderPlacedEvent (incoming):
```json
{
  "orderId": "order-1001",
  "productId": "prod-42",
  "quantity": 2,
  "customerId": "cust-9",
  "timestamp": "2026-02-18T10:20:30Z"
}
```

OrderProcessedEvent (outgoing): `orderId`, `status`, `processedAt`

Quick start

```bash
docker compose up --build -d
```

Optional (if you want custom values):

```bash
cp .env.example .env
docker compose up --build -d
```

Health check

```bash
curl -f http://localhost:8080/health
```

Expected response:

```json
{"status":"UP"}
```

Stop

```bash
docker compose down
```

Remove DB volume too:

```bash
docker compose down -v
```

Configuration

All runtime configuration is environment-driven and documented in `.env.example`.

Main variables:

- `APP_ORDER_MAX_RETRIES` (default `3`)
- `SPRING_DATASOURCE_URL`
- `SPRING_DATASOURCE_USERNAME`
- `SPRING_DATASOURCE_PASSWORD`
- `SPRING_RABBITMQ_HOST`
- `SPRING_RABBITMQ_PORT`
- `SPRING_RABBITMQ_USERNAME`
- `SPRING_RABBITMQ_PASSWORD`

Tests

Unit tests

- Focus on service business logic (idempotency + status transitions).

Integration tests

- End-to-end event flow with RabbitMQ and MySQL via Testcontainers:
  - publish `order.placed`
  - consume and process
  - verify DB update
  - verify `order.processed` publish

Run all tests:

```bash
./mvnw test
```

If wrapper is unavailable:

```bash
mvn test
```

Project structure

- `src/main/java/.../config` → RabbitMQ and listener/container configuration
- `src/main/java/.../service` → listener, processor, publisher, exception handling
- `src/main/java/.../model` → JPA entity and event DTOs
- `src/test/java/...` → unit and integration tests
- `db_init/init.sql` → schema + seed data
- `docker-compose.yml` → local orchestration

Notes for evaluators

This project intentionally demonstrates the core EDA patterns expected for backend microservices:

- asynchronous consume/process/publish pipeline
- manual ACK/NACK semantics
- retry with bounded attempts
- DLQ routing for non-recoverable messages
- transactional persistence and idempotent behavior
