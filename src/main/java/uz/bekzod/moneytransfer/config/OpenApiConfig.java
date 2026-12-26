package uz.bekzod.moneytransfer.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearer";
    private static final String ERROR = "Error";

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info().title("Money transfer service").version("v1"))
                .addSecurityItem(new SecurityRequirement().addList(BEARER))
                .components(new Components()
                        .addSecuritySchemes(BEARER, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))
                        .addSchemas(ERROR, errorSchema()));
    }

    // Every endpoint returns errors in the same format
    @Bean
    OperationCustomizer errorResponse() {
        Content content = new Content().addMediaType("application/problem+json",
                new MediaType().schema(new Schema<>().$ref(ERROR)));
        return (operation, method) -> {
            operation.getResponses().setDefault(new ApiResponse().description("Error").content(content));
            return operation;
        };
    }

    private static Schema<?> errorSchema() {
        return new ObjectSchema()
                .addProperty("status", new IntegerSchema())
                .addProperty("title", new StringSchema())
                .addProperty("detail", new StringSchema())
                .addProperty("instance", new StringSchema())
                .addProperty("code", new StringSchema().example("INSUFFICIENT_FUNDS"))
                .addProperty("errors", new ArraySchema().description("Only for VALIDATION_FAILED")
                        .items(new ObjectSchema()
                                .addProperty("field", new StringSchema())
                                .addProperty("message", new StringSchema())));
    }
}
