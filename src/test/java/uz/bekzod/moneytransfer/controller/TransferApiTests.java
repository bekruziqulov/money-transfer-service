package uz.bekzod.moneytransfer.controller;

import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import uz.bekzod.moneytransfer.IntegrationTest;

@IntegrationTest
class TransferApiTests {

    private static final String TRANSFERS = "/api/transfers";
    private static final String VENDOR_ANSWER = """
            {"reference": "{{jsonPath request.body '$.reference'}}", "status": "%s"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WireMockServer vendor;

    private long ali;
    private long vali;

    @BeforeEach
    void prepare() {
        ali = createUser("ali", "300.00");
        vali = createUser("vali", "0.00");
        vendorDecides("APPROVED");
    }

    // Transfers commit in several transactions, so a test rollback cannot clean them
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM transfers");
        jdbcTemplate.update("DELETE FROM users");
        vendor.resetAll();
    }

    @Test
    void create_whenVendorApproves_thenMovesMoney() throws Exception {
        String location = transfer(ali, vali, "100.50", "key-1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.senderId").value(ali))
                .andExpect(jsonPath("$.receiverId").value(vali))
                .andExpect(jsonPath("$.amount").value(100.50))
                .andExpect(jsonPath("$.finishedAt").isNotEmpty())
                .andReturn().getResponse().getHeader("Location");

        assertBalances("199.50", "100.50");
        mockMvc.perform(get(location).with(user(ali)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void create_whenVendorDeclines_thenReturnsMoneyToSender() throws Exception {
        vendorDecides("DECLINED");

        transfer(ali, vali, "100", "key-1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.finishedAt").isNotEmpty());

        assertBalances("300.00", "0.00");
    }

    @Test
    void create_whenVendorReturns400_thenReturnsMoneyToSender() throws Exception {
        vendorAnswers(WireMock.badRequest());

        transfer(ali, vali, "100", "key-1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        assertBalances("300.00", "0.00");
    }

    @Test
    void create_whenVendorFails_thenKeepsMoneyReserved() throws Exception {
        vendorAnswers(WireMock.serverError());

        transfer(ali, vali, "100", "key-1")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.finishedAt").isEmpty());

        assertBalances("200.00", "0.00");
    }

    @Test
    void create_whenVendorIsTooSlow_thenKeepsMoneyReserved() throws Exception {
        vendorAnswers(okJson(VENDOR_ANSWER.formatted("APPROVED"))
                .withTransformers("response-template").withFixedDelay(2000));

        transfer(ali, vali, "100", "key-1").andExpect(status().isAccepted());

        assertBalances("200.00", "0.00");
    }

    @Test
    void create_whenBalanceIsTooLow_thenSavesNothingAndSkipsVendor() throws Exception {
        transfer(ali, vali, "300.01", "key-1")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

        assertBalances("300.00", "0.00");
        assertThat(transferCount()).isZero();
        assertVendorCalls(0);
    }

    @Test
    void create_whenKeyIsRepeated_thenReturnsFirstTransfer() throws Exception {
        String first = reference(transfer(ali, vali, "300", "key-1").andExpect(status().isCreated()));

        // The balance is empty now, but a repeat still must not fail
        String second = reference(transfer(ali, vali, "300.00", "key-1").andExpect(status().isOk()));

        assertThat(second).isEqualTo(first);
        assertBalances("0.00", "300.00");
        assertVendorCalls(1);
    }

    @Test
    void create_whenKeyIsReusedForAnotherAmount_thenReturnsConflict() throws Exception {
        transfer(ali, vali, "100", "key-1");

        transfer(ali, vali, "150", "key-1")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        assertBalances("200.00", "100.00");
    }

    @Test
    void create_whenReceiverDoesNotExist_thenReturnsNotFound() throws Exception {
        transfer(ali, 999999, "100", "key-1")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
    }

    @Test
    void create_whenReceiverIsSender_thenReturnsBadRequest() throws Exception {
        transfer(ali, ali, "100", "key-1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SELF_TRANSFER"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "10.005", "123456789012345678"})
    void create_whenAmountIsInvalid_thenReturnsBadRequest(String amount) throws Exception {
        transfer(ali, vali, amount, "key-1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("amount"));
    }

    @Test
    void create_whenKeyAndBodyAreInvalid_thenListsBoth() throws Exception {
        mockMvc.perform(post(TRANSFERS).with(user(ali))
                        .header("Idempotency-Key", "x".repeat(65))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field",
                        containsInAnyOrder("Idempotency-Key", "receiverId", "amount")));
    }

    @Test
    void create_whenKeyIsMissing_thenReturnsBadRequest() throws Exception {
        mockMvc.perform(post(TRANSFERS).with(user(ali))
                        .contentType(MediaType.APPLICATION_JSON).content(body(vali, "100")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"))
                .andExpect(jsonPath("$.errors[0].message").value("is required"));
    }

    @Test
    void create_whenTokenIsMissing_thenReturnsUnauthorized() throws Exception {
        mockMvc.perform(post(TRANSFERS).header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(body(vali, "100")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("WWW-Authenticate"));
    }

    @Test
    void create_whenSenderIsNotInDatabase_thenReturnsUnauthorized() throws Exception {
        transfer(999999, vali, "100", "key-1")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        assertVendorCalls(0);
    }

    @Test
    void create_whenTwoTransfersCompeteForSameMoney_thenOnlyOnePasses() throws Exception {
        List<Integer> statuses = runTogether(List.of(
                () -> httpStatus(transfer(ali, vali, "300", "key-1")),
                () -> httpStatus(transfer(ali, vali, "300", "key-2"))));

        assertThat(statuses).containsExactlyInAnyOrder(201, 422);
        assertBalances("0.00", "300.00");
    }

    @Test
    void create_whenSameKeyComesInParallel_thenMovesMoneyOnce() throws Exception {
        List<Integer> statuses = runTogether(IntStream.range(0, 8)
                .<Callable<Integer>>mapToObj(i -> () -> httpStatus(transfer(ali, vali, "100", "key-1")))
                .toList());

        assertThat(statuses).containsOnly(200, 201).containsOnlyOnce(201);
        assertBalances("200.00", "100.00");
        assertVendorCalls(1);
    }

    @Test
    void create_whenUsersPayEachOtherInParallel_thenNoDeadlock() throws Exception {
        jdbcTemplate.update("UPDATE users SET balance = 300 WHERE id = ?", vali);

        List<Integer> statuses = runTogether(IntStream.range(0, 20).boxed()
                .<Callable<Integer>>flatMap(i -> Stream.of(
                        () -> httpStatus(transfer(ali, vali, "10", "key-" + i)),
                        () -> httpStatus(transfer(vali, ali, "10", "key-" + i))))
                .toList());

        assertThat(statuses).containsOnly(201);
        assertBalances("300.00", "300.00");
    }

    @Test
    void get_whenTransferIsPending_thenOnlySenderSeesIt() throws Exception {
        vendorAnswers(WireMock.serverError());
        String url = TRANSFERS + "/" + reference(transfer(ali, vali, "100", "key-1"));

        mockMvc.perform(get(url).with(user(ali))).andExpect(status().isOk());
        mockMvc.perform(get(url).with(user(vali))).andExpect(status().isForbidden());
    }

    @Test
    void get_whenTransferIsCompleted_thenOnlyParticipantsSeeIt() throws Exception {
        long gani = createUser("gani", "0.00");
        String url = TRANSFERS + "/" + reference(transfer(ali, vali, "100", "key-1"));

        mockMvc.perform(get(url).with(user(vali))).andExpect(status().isOk());
        mockMvc.perform(get(url).with(user(gani))).andExpect(status().isForbidden());
    }

    @Test
    void get_whenTransferDoesNotExist_thenReturnsNotFound() throws Exception {
        mockMvc.perform(get(TRANSFERS + "/7f3c9a2e-5b1d-4e8a-9c6f-2d4b8e1a0f35").with(user(ali)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"));
    }

    private ResultActions transfer(long sender, long receiver, String amount, String key) throws Exception {
        return mockMvc.perform(post(TRANSFERS)
                .with(user(sender))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(receiver, amount)));
    }

    private static String body(long receiver, String amount) {
        return """
                {"receiverId": %d, "amount": %s}
                """.formatted(receiver, amount);
    }

    private static RequestPostProcessor user(long id) {
        return jwt().jwt(token -> token.subject(String.valueOf(id)));
    }

    private static int httpStatus(ResultActions result) {
        return result.andReturn().getResponse().getStatus();
    }

    private static String reference(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.reference");
    }

    private static List<Integer> runTogether(List<Callable<Integer>> calls) throws Exception {
        List<Integer> results = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (Future<Integer> future : executor.invokeAll(calls)) {
                results.add(future.get());
            }
        }
        return results;
    }

    private void vendorDecides(String status) {
        vendorAnswers(okJson(VENDOR_ANSWER.formatted(status)).withTransformers("response-template"));
    }

    private void vendorAnswers(ResponseDefinitionBuilder response) {
        vendor.stubFor(WireMock.post("/api/v1/payments").willReturn(response));
    }

    private void assertVendorCalls(int count) {
        vendor.verify(count, postRequestedFor(anyUrl()));
    }

    private void assertBalances(String expectedAli, String expectedVali) {
        assertThat(balance(ali)).isEqualByComparingTo(expectedAli);
        assertThat(balance(vali)).isEqualByComparingTo(expectedVali);
    }

    private BigDecimal balance(long userId) {
        return jdbcTemplate.queryForObject("SELECT balance FROM users WHERE id = ?", BigDecimal.class, userId);
    }

    private long transferCount() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM transfers", Long.class);
    }

    private long createUser(String username, String balance) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO users (username, password_hash, balance) VALUES (?, 'hash', ?::numeric) RETURNING id",
                Long.class, username, balance);
    }
}
