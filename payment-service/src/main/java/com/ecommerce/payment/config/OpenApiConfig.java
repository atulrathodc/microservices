package com.ecommerce.payment.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI paymentServiceOpenAPI(
            @Value("${server.port:8083}") int serverPort,
            @Value("${API_GATEWAY_PORT:8080}") int gatewayPort) {
        return new OpenAPI()
                .info(new Info()
                        .title("Payment Service API")
                        .version("1.0.0")
                        .description("Event-sourced payment records, Redis idempotency tracking, and H2 payment event store endpoints."))
                .servers(List.of(
                        new Server().url("http://localhost:" + gatewayPort).description("API Gateway"),
                        new Server().url("http://localhost:" + serverPort).description("Direct Payment Service")
                ));
    }
}
