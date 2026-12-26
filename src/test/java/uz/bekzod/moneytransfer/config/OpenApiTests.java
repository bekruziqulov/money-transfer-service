package uz.bekzod.moneytransfer.config;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import uz.bekzod.moneytransfer.IntegrationTest;

@IntegrationTest
class OpenApiTests {

    private static final String CREATE_TRANSFER = "$.paths['/api/transfers'].post";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void swaggerUi_whenTokenIsMissing_thenOpens() throws Exception {
        mockMvc.perform(get("/swagger-ui.html")).andExpect(redirectedUrl("/swagger-ui/index.html"));
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void apiDocs_whenTokenIsMissing_thenDescribesTransfer() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(CREATE_TRANSFER + ".parameters[*].name", contains("Idempotency-Key")))
                .andExpect(jsonPath(CREATE_TRANSFER + ".responses.keys()",
                        containsInAnyOrder("200", "201", "202", "default")))
                .andExpect(jsonPath(CREATE_TRANSFER + ".responses['201'].content['application/json']").exists());
    }

    @Test
    void apiDocs_whenEndpointIsOpen_thenNeedsNoToken() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.security[0].bearer").exists())
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/users'].post.security").isEmpty());
    }
}
