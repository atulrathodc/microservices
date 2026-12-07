FROM gradle:8.12.1-jdk21-alpine AS builder
WORKDIR /workspace

COPY build.gradle settings.gradle ./
COPY common-events/build.gradle common-events/build.gradle
COPY api-gateway/build.gradle api-gateway/build.gradle
COPY product-service/build.gradle product-service/build.gradle
COPY order-service/build.gradle order-service/build.gradle
COPY payment-service/build.gradle payment-service/build.gradle

COPY common-events/src common-events/src
COPY api-gateway/src api-gateway/src
COPY product-service/src product-service/src
COPY order-service/src order-service/src
COPY payment-service/src payment-service/src

RUN gradle bootJar --no-daemon --parallel

FROM eclipse-temurin:21-jre-alpine AS product-service
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
COPY --from=builder /workspace/product-service/build/libs/product-service-1.0.0.jar app.jar
USER app:app
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM eclipse-temurin:21-jre-alpine AS order-service
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
COPY --from=builder /workspace/order-service/build/libs/order-service-1.0.0.jar app.jar
USER app:app
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM eclipse-temurin:21-jre-alpine AS payment-service
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
COPY --from=builder /workspace/payment-service/build/libs/payment-service-1.0.0.jar app.jar
USER app:app
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM eclipse-temurin:21-jre-alpine AS api-gateway
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
COPY --from=builder /workspace/api-gateway/build/libs/api-gateway-1.0.0.jar app.jar
USER app:app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
