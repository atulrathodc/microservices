package com.ecommerce.product.config;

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
    public OpenAPI productServiceOpenAPI(
            @Value("${server.port:8081}") int serverPort,
            @Value("${API_GATEWAY_PORT:8080}") int gatewayPort) {
        return new OpenAPI()
                .info(new Info()
                        .title("Product & Inventory Service API")
                        .version("1.0.0")
                        .description("Event-sourced product catalog, inventory stock adjustments, Redis cache, and H2 event store endpoints."))
                .servers(List.of(
                        new Server().url("http://localhost:" + gatewayPort).description("API Gateway"),
                        new Server().url("http://localhost:" + serverPort).description("Direct Product Service")
                ));
    }
}
