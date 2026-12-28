package uz.bekzod.moneytransfer.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import uz.bekzod.moneytransfer.IntegrationTest;
import uz.bekzod.moneytransfer.entity.User;
import uz.bekzod.moneytransfer.repository.UserRepository;

@IntegrationTest
@Transactional
class AuthApiTests {

    private static final String PASSWORD = "password123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    private long userId;

    @BeforeEach
    void createUser() {
        userId = userRepository.saveAndFlush(new User("login_user", passwordEncoder.encode(PASSWORD))).getId();
    }

    @Test
    void login_whenCredentialsAreValid_thenTokenOpensOwnData() throws Exception {
        String response = login("Login_User", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(3600))
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(response, "$.accessToken");

        getUser(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("login_user"));
    }

    @ParameterizedTest
    @CsvSource({"login_user, wrong-password", "unknown_user, password123"})
    void login_whenCredentialsAreWrong_thenDoesNotTellWhichOne(String username, String password) throws Exception {
        login(username, password)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.detail").value("Username or password is incorrect"));
    }

    @Test
    void login_whenUsernameHasZeroCharacter_thenReturnsUnauthorized() throws Exception {
        login("login\\u0000user", PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void login_whenPasswordIsOverBcryptLimit_thenReturnsUnauthorized() throws Exception {
        login("login_user", "x".repeat(100)).andExpect(status().isUnauthorized());
    }

    @Test
    void login_whenFieldsAreMissing_thenReturnsBadRequest() throws Exception {
        login("", "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    @Test
    void getUser_whenTokenIsMissing_thenReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/users/" + userId))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void getUser_whenSignatureIsChanged_thenReturnsUnauthorized() throws Exception {
        String token = token(Instant.now());
        String signature = token.substring(token.lastIndexOf('.') + 1);
        String forged = token.replace(signature, new StringBuilder(signature).reverse());

        getUser(forged).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void getUser_whenTokenIsExpired_thenReturnsUnauthorized() throws Exception {
        getUser(token(Instant.now().minusSeconds(7200))).andExpect(status().isUnauthorized());
    }

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username": "%s", "password": "%s"}
                        """.formatted(username, password)));
    }

    private ResultActions getUser(String token) throws Exception {
        return mockMvc.perform(get("/api/users/" + userId).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private String token(Instant issuedAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(userId))
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(3600))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
