package com.sconex.ticketmanagement.config;

import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.sconex.ticketmanagement.exception.ErrorResponse;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

@Configuration
public class OpenApiConfig {

    private static final String DESCRIPTION = """
            **Authentication**: POST /api/auth/login, then send 'Authorization: Bearer <accessToken>'.

            **Project context**: project endpoints take the project id in the URL. X-Project-Id is optional
            and must match when sent. Access is always verified server-side.

            **Ticket numbers**: T{SEQUENCE}-{PROJECT_CODE}-{YYYYMMDD}, for example T1-ORGI-20261208.
            One continuous sequence per project, shared by all ticket types. Date is in the project time zone.

            **Workflow**: NEW -> ASSIGNED -> IN_PROGRESS -> RESOLVED -> CLOSED. A resolved ticket closes
            automatically 24 hours after resolution and can be reopened (to IN_PROGRESS) only before that.

            **Pagination**: page (0-based), size (max 100), sort=field,asc or desc.

            **Errors**: {timestamp, status, errorCode, message, details[], path}.
            """;

    @Bean
    OpenAPI openApi() {
        Components components = new Components().addSecuritySchemes("bearer",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"));
        ModelConverters.getInstance().readAll(ErrorResponse.class).forEach(components::addSchemas);
        return new OpenAPI()
                .info(new Info().title("Incident, Problem and Enhancement Management API").version("1.0")
                        .description(DESCRIPTION))
                .components(components)
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }

    @Bean
    OperationCustomizer commonDocs() {
        return (operation, handlerMethod) -> {
            if (operation.getParameters() != null
                    && operation.getParameters().stream().anyMatch(p -> "projectId".equals(p.getName()))) {
                operation.addParametersItem(new HeaderParameter().name("X-Project-Id").required(false)
                        .description("Optional; must equal the projectId in the URL").schema(new Schema<>().type("integer")));
            }
            Content error = new Content().addMediaType("application/json", new MediaType()
                    .schema(new Schema<>().$ref("#/components/schemas/ErrorResponse")));
            operation.getResponses().addApiResponse("default",
                    new ApiResponse().description("Error").content(error));
            return operation;
        };
    }
}
