# EventShop — Event-Sourced E-Commerce Microservices

Full-stack e-commerce platform built with **Spring Boot 3.4 (Java 21)**, **Event Sourcing & CQRS**, **Apache Kafka**, **Redis**, **H2 Database**, **Prometheus**, and a **Next.js 15** frontend — fully containerized with **Docker Compose** (no external Kafka, Redis, or Prometheus installation required).

## Architecture

| Service / Component | Port | Responsibility |
| --- | --- | --- |
| `frontend` (Next.js 15) | `3000` | Storefront, Redis Cart, Event Store Timeline Inspector, Aggregate Replay, Prometheus Dashboard |
| `api-gateway` | `8080` | Spring Cloud Gateway MVC routing `/api/**` + `/actuator/prometheus` |
| `product-service` | `8081` | Event-sourced Product & Inventory catalog (`product_event_store` + `product_view` in H2), Redis read cache, Kafka stock reservation & compensation |
| `order-service` | `8082` | Event-sourced Order aggregate (`order_event_store` + `order_view` in H2), Redis Cart (`cart:{sessionId}`), Kafka Saga orchestration, Aggregate Replay |
| `payment-service` | `8083` | Event-sourced Payment processor (`payment_event_store` + `payment_view` in H2), Redis idempotency lock (`payment:idempotency:{orderId}`) |
| `kafka` (Apache Kafka KRaft) | internal `9092` | Topics: `ecommerce.product.events`, `ecommerce.order.events`, `ecommerce.payment.events` |
| `redis` (Redis 7) | internal `6379` | Product catalog cache, Order snapshot cache, Shopping cart, Payment idempotency |
| `prometheus` | `9090` | Scrapes `/actuator/prometheus` from `api-gateway`, `product-service`, `order-service`, `payment-service` (`http://localhost:9090/query`) |

## Event Sourcing & Saga Flow

1. **Place Order** (`POST /api/orders`): `order-service` appends `OrderCreated` to H2 `order_event_store` and publishes to `ecommerce.order.events`.
2. **Reserve Stock**: `product-service` consumes `OrderCreated`, rehydrates each `ProductAggregate` from `product_event_store`, appends `StockAdjusted` (`-qty`), evicts Redis cache, and publishes `StockReserved` (or `StockReservationFailed`).
3. **Process Payment**: `order-service` consumes `StockReserved` and emits `OrderStockReserved`. `payment-service` acquires a Redis idempotency lock, appends `PaymentProcessed` (or `PaymentFailed` when a declined card is selected), and publishes to `ecommerce.payment.events`.
4. **Confirm or Compensate**:
   - On `PaymentProcessed`: `order-service` appends `OrderPaymentSucceeded` + `OrderConfirmed`.
   - On `PaymentFailed`: `order-service` appends `OrderPaymentFailed` + `OrderCancelled (releaseStock=true)`, and `product-service` compensates by restoring stock (`StockReleased`).

## How to Run the App

### Prerequisites

- **Docker** and **Docker Compose** (v2+) installed and running.
- No local installation of Kafka, Redis, Prometheus, Java, or Node.js is required.

### Step 1: (Optional) Configure Ports or Stripe Test Key

By default, `payment-service` runs in built-in `STRIPE_SANDBOX_SIMULATOR` mode and uses ports `3000`, `8080`–`8083`, and `9090`. To customize host ports (e.g., if any default port is already in use) or provide a Stripe test secret key, create a `.env` file from the template:

```bash
cp .env.example .env
```

Edit `.env` as needed (`FRONTEND_PORT`, `API_GATEWAY_PORT`, `PRODUCT_SERVICE_PORT`, `ORDER_SERVICE_PORT`, `PAYMENT_SERVICE_PORT`, `PROMETHEUS_PORT`, `STRIPE_SECRET_KEY`, `STRIPE_CURRENCY`).

### Step 2: Build and Start the Stack

From the repository root, build all images and start every service (Kafka, Redis, Prometheus, all 4 Spring Boot microservices, and the Next.js frontend):

```bash
docker compose up -d --build --wait
```

Or using the helper script:

```bash
chmod +x scripts/start-all.sh scripts/stop-all.sh
./scripts/start-all.sh
```

> **Note:** On the first run, building the Gradle and Next.js images and waiting for all healthchecks takes ~1–2 minutes.

### Step 3: Verify All Services Are Healthy

Check container status (all 8 containers should show `healthy`):

```bash
docker compose ps
```

Follow logs across all services (or for a single service, e.g., `order-service`):

```bash
docker compose logs -f
docker compose logs -f order-service
```

### Step 4: Open the Application

Once healthy, open the app and endpoints in your browser:

- **Storefront UI (Frontend):** `http://localhost:3000`
- **API Gateway & Aggregated Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **Prometheus UI:** `http://localhost:9090/query`
- **Product Service:** `http://localhost:8081/swagger-ui.html` | Health: `http://localhost:8081/actuator/health`
- **Order Service:** `http://localhost:8082/swagger-ui.html` | Health: `http://localhost:8082/actuator/health`
- **Payment Service:** `http://localhost:8083/swagger-ui.html` | Health: `http://localhost:8083/actuator/health`

*(If you changed ports in `.env`, replace the default port numbers above with your configured values.)*

### Step 5: Stop the App

Stop and remove all running containers and the Docker network:

```bash
docker compose down
# or ./scripts/stop-all.sh
```

## Running Unit Tests

If you have Java 21 and Gradle installed locally, you can run the Spring Boot unit tests with:

```bash
gradle test --parallel
```

## Prometheus Metrics

Prometheus starts automatically inside Docker Compose using `monitoring/prometheus.yml`, scraping `/actuator/prometheus` across all backend containers. Query metrics at `http://localhost:9090/query` or in the **Prometheus** tab of the frontend UI, e.g.:

- `ecommerce_events_appended_total`
- `ecommerce_orders_created_total`
- `ecommerce_orders_confirmed_total`
- `ecommerce_orders_cancelled_total`
- `ecommerce_inventory_reserved_total`
- `ecommerce_payments_processed_total`
- `ecommerce_redis_cache_hits_total`

## H2 Consoles

- Product Service: `http://localhost:8081/h2-console` (`jdbc:h2:mem:productdb`, user: `sa`, empty password)
- Order Service: `http://localhost:8082/h2-console` (`jdbc:h2:mem:orderdb`, user: `sa`, empty password)
- Payment Service: `http://localhost:8083/h2-console` (`jdbc:h2:mem:paymentdb`, user: `sa`, empty password)
# microservices
