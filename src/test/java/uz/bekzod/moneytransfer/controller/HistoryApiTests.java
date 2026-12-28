package uz.bekzod.moneytransfer.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import uz.bekzod.moneytransfer.IntegrationTest;

@IntegrationTest
@Transactional
class HistoryApiTests {

    private static final String DECEMBER = "from=2026-12-01&to=2026-12-31";
    private static final String NOON = "2026-12-10T12:00:00Z";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long ali;
    private long vali;

    @BeforeEach
    void createUsers() {
        ali = createUser("ali");
        vali = createUser("vali");
    }

    @Test
    void history_whenUserIsSender_thenShowsEveryStatus() throws Exception {
        insertTransfer(ali, vali, 1, "COMPLETED", NOON);
        insertTransfer(ali, vali, 2, "PENDING", NOON);
        insertTransfer(ali, vali, 3, "REJECTED", NOON);

        history(ali, DECEMBER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].status", containsInAnyOrder("COMPLETED", "PENDING", "REJECTED")))
                .andExpect(jsonPath("$.items[0].direction").value("OUTGOING"))
                .andExpect(jsonPath("$.items[0].counterpartyId").value(vali));
    }

    @Test
    void history_whenUserIsReceiver_thenShowsOnlyCompleted() throws Exception {
        insertTransfer(ali, vali, 1, "COMPLETED", NOON);
        insertTransfer(ali, vali, 2, "PENDING", NOON);
        insertTransfer(ali, vali, 3, "REJECTED", NOON);

        history(vali, DECEMBER)
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.items[0].direction").value("INCOMING"))
                .andExpect(jsonPath("$.items[0].counterpartyId").value(ali));
    }

    @Test
    void history_whenTransferIsBetweenOthers_thenHidesIt() throws Exception {
        insertTransfer(vali, createUser("gani"), 1, "COMPLETED", NOON);

        history(ali, DECEMBER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    // 2 December in Tashkent is from 1 December 19:00 to 2 December 19:00 in UTC
    @ParameterizedTest
    @CsvSource({
            "2026-12-01T18:59:59.999Z, 0",
            "2026-12-01T19:00:00Z,     1",
            "2026-12-02T18:59:59.999Z, 1",
            "2026-12-02T19:00:00Z,     0"})
    void history_whenOneDayIsAsked_thenUsesTashkentMidnight(String createdAt, int expected) throws Exception {
        insertTransfer(ali, vali, 1, "COMPLETED", createdAt);

        history(ali, "from=2026-12-02&to=2026-12-02").andExpect(jsonPath("$.totalItems").value(expected));
    }

    @Test
    void history_whenMoneyArrivesNextDay_thenReceiverSeesItOnThatDay() throws Exception {
        insertTransfer(ali, vali, 1, "COMPLETED", "2026-12-01T12:00:00Z", "2026-12-02T12:00:00Z");

        history(ali, "from=2026-12-01&to=2026-12-01").andExpect(jsonPath("$.totalItems").value(1));
        history(ali, "from=2026-12-02&to=2026-12-02").andExpect(jsonPath("$.totalItems").value(0));
        history(vali, "from=2026-12-01&to=2026-12-01").andExpect(jsonPath("$.totalItems").value(0));
        history(vali, "from=2026-12-02&to=2026-12-02").andExpect(jsonPath("$.totalItems").value(1));
    }

    @Test
    void history_whenIncomingMoneyWasDelayed_thenSortsItByArrival() throws Exception {
        insertTransfer(ali, vali, 1, "COMPLETED", "2026-12-01T12:00:00Z", "2026-12-03T12:00:00Z");
        insertTransfer(vali, ali, 2, "COMPLETED", "2026-12-02T12:00:00Z", "2026-12-04T12:00:00Z");

        history(vali, DECEMBER).andExpect(jsonPath("$.items[*].amount", contains(1.0, 2.0)));
    }

    @Test
    void history_whenThereAreSeveralPages_thenSplitsNewestFirst() throws Exception {
        for (int day = 1; day <= 5; day++) {
            insertTransfer(ali, vali, day, "COMPLETED", "2026-12-0" + day + "T12:00:00Z");
        }

        history(ali, DECEMBER + "&page=0&size=2")
                .andExpect(jsonPath("$.items[*].amount", contains(5.0, 4.0)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalItems").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
        history(ali, DECEMBER + "&page=2&size=2").andExpect(jsonPath("$.items[*].amount", contains(1.0)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "page=2147483647", "size=0", "size=101"})
    void history_whenPageIsInvalid_thenReturnsBadRequest(String page) throws Exception {
        history(ali, DECEMBER + "&" + page)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(page.substring(0, page.indexOf('='))));
    }

    @ParameterizedTest
    @CsvSource({
            "from=2026-12-02&to=2026-12-01,       INVALID_DATE_RANGE",
            "from=2026-12-01&to=+10000-01-01,     INVALID_DATE_RANGE",
            "from=2026-12-01&to=+999999999-12-31, INVALID_DATE_RANGE",
            "from=0000-12-31&to=2026-12-01,       INVALID_DATE_RANGE",
            "from=-999999999-01-01&to=2026-12-01, INVALID_DATE_RANGE",
            "from=2026-12-01,                     BAD_REQUEST",
            "from=01.12.2026&to=2026-12-02,       BAD_REQUEST"})
    void history_whenDatesAreInvalid_thenReturnsBadRequest(String query, String code) throws Exception {
        history(ali, query)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void history_whenIntervalIsTheWidestAllowed_thenReturnsTransfers() throws Exception {
        insertTransfer(ali, vali, 1, "COMPLETED", NOON);

        history(ali, "from=0001-01-01&to=9999-12-31")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1));
    }

    @Test
    void history_whenUserIsNotSelf_thenReturnsForbidden() throws Exception {
        mockMvc.perform(get("/api/users/" + vali + "/history?" + DECEMBER)
                        .with(jwt().jwt(token -> token.subject(String.valueOf(ali)))))
                .andExpect(status().isForbidden());
    }

    private ResultActions history(long userId, String query) throws Exception {
        return mockMvc.perform(get("/api/users/" + userId + "/history?" + query)
                .with(jwt().jwt(token -> token.subject(String.valueOf(userId)))));
    }

    private long createUser(String username) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO users (username, password_hash) VALUES (?, 'hash') RETURNING id", Long.class, username);
    }

    private void insertTransfer(long sender, long receiver, int amount, String status, String createdAt) {
        insertTransfer(sender, receiver, amount, status, createdAt, createdAt);
    }

    private void insertTransfer(
            long sender, long receiver, int amount, String status, String createdAt, String finishedAt) {
        jdbcTemplate.update("""
                INSERT INTO transfers (reference, sender_id, receiver_id, amount, status,
                                       created_at, idempotency_key, next_attempt_at, finished_at)
                VALUES (gen_random_uuid(), ?, ?, ?, ?, ?::timestamptz, gen_random_uuid(), now(),
                        CASE WHEN ? = 'PENDING' THEN NULL ELSE ?::timestamptz END)
                """, sender, receiver, amount, status, createdAt, status, finishedAt);
    }
}
