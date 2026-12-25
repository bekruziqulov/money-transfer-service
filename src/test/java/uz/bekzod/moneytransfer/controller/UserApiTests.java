package uz.bekzod.moneytransfer.controller;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import uz.bekzod.moneytransfer.IntegrationTest;

@IntegrationTest
@Transactional
class UserApiTests {

    private static final String USERS = "/api/users";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void create_whenRequestIsValid_thenReturnsUserThatCanBeRead() throws Exception {
        String location = createUser("New_User", "password123")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.username").value("new_user"))
                .andExpect(jsonPath("$.balance").value(0.0))
                .andExpect(header().exists("Location"))
                .andReturn().getResponse().getHeader("Location");

        String id = location.substring(location.lastIndexOf('/') + 1);
        mockMvc.perform(get(location).with(user(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("new_user"));
    }

    @Test
    void create_whenUsernameDiffersOnlyByCase_thenReturnsConflict() throws Exception {
        createUser("same_name", "password123").andExpect(status().isCreated());

        createUser("SAME_NAME", "password123")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
    }

    @Test
    void create_whenFieldsAreInvalid_thenListsEveryField() throws Exception {
        createUser("a!", "short")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("username", "password")));
    }

    @Test
    void create_whenPasswordIsOver72Bytes_thenReturnsBadRequest() throws Exception {
        // 40 Cyrillic letters take 80 bytes
        createUser("new_user", "\u0436".repeat(40))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("must be at most 72 bytes"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"username\": null, \"password\": null}"})
    void create_whenFieldsAreMissing_thenReturnsBadRequest(String body) throws Exception {
        mockMvc.perform(post(USERS).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    @Test
    void create_whenJsonIsBroken_thenReturnsBadRequest() throws Exception {
        mockMvc.perform(post(USERS).contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void get_whenUserDoesNotExist_thenReturnsNotFound() throws Exception {
        mockMvc.perform(get(USERS + "/999999").with(user("1")))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("User 999999 not found"));
    }

    @Test
    void get_whenUserIsNotSelf_thenReturnsForbidden() throws Exception {
        String location = createUser("other_user", "password123").andReturn().getResponse().getHeader("Location");

        mockMvc.perform(get(location).with(user("0")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.balance").doesNotExist());
    }

    @Test
    void get_whenIdIsNotNumber_thenReturnsBadRequest() throws Exception {
        mockMvc.perform(get(USERS + "/abc").with(user("1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void delete_whenMethodIsNotSupported_thenReturnsMethodNotAllowed() throws Exception {
        mockMvc.perform(delete(USERS + "/1").with(user("1")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    private static RequestPostProcessor user(String id) {
        return jwt().jwt(token -> token.subject(id));
    }

    private ResultActions createUser(String username, String password) throws Exception {
        return mockMvc.perform(post(USERS)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username": "%s", "password": "%s"}
                        """.formatted(username, password)));
    }
}
