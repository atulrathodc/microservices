#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

echo "Building and starting EventShop Docker Compose stack (Kafka, Redis, Prometheus, Microservices, Frontend)..."
docker compose up -d --build

echo ""
echo "All services started in Docker Compose!"
echo "  Frontend:        http://localhost:${FRONTEND_PORT:-3000}"
echo "  API Gateway:     http://localhost:${API_GATEWAY_PORT:-8080} (Aggregated Swagger: http://localhost:${API_GATEWAY_PORT:-8080}/swagger-ui.html)"
echo "  Product Service: http://localhost:${PRODUCT_SERVICE_PORT:-8081} (Swagger: /swagger-ui.html, H2: /h2-console, Metrics: /actuator/prometheus)"
echo "  Order Service:   http://localhost:${ORDER_SERVICE_PORT:-8082} (Swagger: /swagger-ui.html, H2: /h2-console, Metrics: /actuator/prometheus)"
echo "  Payment Service: http://localhost:${PAYMENT_SERVICE_PORT:-8083} (Swagger: /swagger-ui.html, H2: /h2-console, Metrics: /actuator/prometheus)"
echo "  Prometheus:      http://localhost:${PROMETHEUS_PORT:-9090}/query"
