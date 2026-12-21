package com.Minh.backend.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    private static final String BEARER_SCHEME_NAME = "bearerAuth";

    @Value("${app.version:1.0.0}")
    private String appVersion;

    @Bean
    public OpenAPI webhookEngineOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Idempotent Payment & Invoice Webhook Engine API")
                        .version(appVersion)
                        .description("RESTful APIs for HMAC-authenticated webhook ingestion, "
                                + "2-layer idempotency (Redis + MySQL), JobRunr invoice settlement, "
                                + "JWT Dashboard Auth (with Refresh Token Rotation & Revocation), "
                                + "simulator testing, and dead-letter replay.")
                        .contact(new Contact().name("Backend Engineering")))
                .servers(List.of(
                        new Server().url("http://localhost:8080").description("Local Development Server")
                ))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME_NAME))
                .components(new Components().addSecuritySchemes(
                        BEARER_SCHEME_NAME,
                        new SecurityScheme()
                                .name(BEARER_SCHEME_NAME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                ));
    }
}
