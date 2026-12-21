package com.cardarena.server.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

  private static final String BEARER = "bearer-jwt";

  @Bean
  OpenAPI cardArenaOpenApi() {
    return new OpenAPI()
        .info(new Info()
            .title("Texas Hold'em Arena API")
            .version("2.0.0")
            .description("REST API for accounts, rooms, match history and the leaderboard. "
                + "Live game state is delivered over STOMP at /ws."))
        .components(new Components().addSecuritySchemes(BEARER,
            new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
                .bearerFormat("JWT")))
        .addSecurityItem(new SecurityRequirement().addList(BEARER));
  }
}
