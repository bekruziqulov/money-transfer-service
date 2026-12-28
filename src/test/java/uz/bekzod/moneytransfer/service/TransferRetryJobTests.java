package uz.bekzod.moneytransfer.service;

import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import uz.bekzod.moneytransfer.IntegrationTest;
import uz.bekzod.moneytransfer.client.VendorDecision;
import uz.bekzod.moneytransfer.dto.CreateTransferRequest;

@IntegrationTest
class TransferRetryJobTests {

    private static final Duration DUE = Duration.ofSeconds(-1);

    @Autowired
    private TransferRetryJob job;

    @Autowired
    private TransferLedger ledger;

    @Autowired
    private TransferService transferService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WireMockServer vendor;

    private long sender;
    private long receiver;

    @BeforeEach
    void createUsers() {
        sender = createUser("sender");
        receiver = createUser("receiver");
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM transfers");
        jdbcTemplate.update("DELETE FROM users");
        vendor.resetAll();
    }

    @Test
    void retryPending_whenVendorApproves_thenCreditsReceiver() {
        UUID reference = insertPending(DUE);
        vendorDecides("APPROVED");

        job.retryPending();

        assertThat(status(reference)).isEqualTo("COMPLETED");
        assertThat(balance(receiver)).isEqualByComparingTo("100");
        vendor.verify(1, postRequestedFor(anyUrl())
                .withRequestBody(matchingJsonPath("$.reference", equalTo(reference.toString()))));
    }

    @Test
    void retryPending_whenVendorDeclines_thenReturnsMoneyToSender() {
        UUID reference = insertPending(DUE);
        vendorDecides("DECLINED");

        job.retryPending();

        assertThat(status(reference)).isEqualTo("REJECTED");
        assertThat(balance(sender)).isEqualByComparingTo("100");
    }

    @Test
    void retryPending_whenVendorStillFails_thenSchedulesNextAttempt() {
        UUID reference = insertPending(DUE);
        vendorAnswers(serverError());

        job.retryPending();

        assertThat(status(reference)).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT attempts FROM transfers WHERE reference = ?", Integer.class, reference)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT next_attempt_at FROM transfers WHERE reference = ?", Timestamp.class, reference)
                .toInstant()).isCloseTo(Instant.now().plusSeconds(60), within(10, ChronoUnit.SECONDS));
        vendor.verify(1, postRequestedFor(anyUrl()));
    }

    @Test
    void retryPending_whenTransferIsNotDue_thenSkipsIt() {
        insertPending(Duration.ofSeconds(20));

        job.retryPending();

        vendor.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void retryPending_whenTwoInstancesRun_thenEachTransferIsSentOnce() {
        List<UUID> references = Stream.generate(() -> insertPending(DUE)).limit(10).toList();
        vendorDecides("APPROVED");

        CompletableFuture.allOf(
                CompletableFuture.runAsync(job::retryPending),
                CompletableFuture.runAsync(job::retryPending)).join();

        assertThat(references).allMatch(reference -> status(reference).equals("COMPLETED"));
        assertThat(balance(receiver)).isEqualByComparingTo("1000");
        vendor.verify(10, postRequestedFor(anyUrl()));
    }

    @Test
    void settle_whenRequestAndJobFinishTogether_thenCreditsOnce() {
        UUID reference = insertPending(DUE);

        CompletableFuture.allOf(Stream.generate(() -> CompletableFuture.runAsync(
                        () -> ledger.settle(reference, VendorDecision.APPROVED)))
                .limit(4).toArray(CompletableFuture[]::new)).join();

        assertThat(balance(receiver)).isEqualByComparingTo("100");
    }

    @Test
    void retryPending_whenConnectionWasLostDuringCredit_thenFinishesTransfer() {
        jdbcTemplate.update("UPDATE users SET balance = 100 WHERE id = ?", sender);
        vendorDecides("APPROVED");

        breakConnectionOnCredit();
        try {
            assertThatThrownBy(() -> transferService.create(
                    sender, "key", new CreateTransferRequest(receiver, new BigDecimal("100"))))
                    .isInstanceOf(DataAccessException.class);
        } finally {
            restoreCredit();
        }

        UUID reference = jdbcTemplate.queryForObject("SELECT reference FROM transfers", UUID.class);
        assertThat(status(reference)).isEqualTo("PENDING");
        assertThat(balance(sender)).isEqualByComparingTo("0");
        assertThat(balance(receiver)).isEqualByComparingTo("0");

        jdbcTemplate.update("UPDATE transfers SET next_attempt_at = now() - interval '1 second'");
        job.retryPending();

        assertThat(status(reference)).isEqualTo("COMPLETED");
        assertThat(balance(sender)).isEqualByComparingTo("0");
        assertThat(balance(receiver)).isEqualByComparingTo("100");
        vendor.verify(2, postRequestedFor(anyUrl())
                .withRequestBody(matchingJsonPath("$.reference", equalTo(reference.toString()))));
    }

    // PostgreSQL closes the connection that adds money to a balance
    private void breakConnectionOnCredit() {
        jdbcTemplate.execute("""
                CREATE FUNCTION break_connection() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    PERFORM pg_terminate_backend(pg_backend_pid());
                    RETURN NEW;
                END $$
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER break_connection_on_credit BEFORE UPDATE ON users
                FOR EACH ROW WHEN (NEW.balance > OLD.balance) EXECUTE FUNCTION break_connection()
                """);
    }

    private void restoreCredit() {
        jdbcTemplate.execute("DROP FUNCTION break_connection CASCADE");
    }

    private void vendorDecides(String status) {
        vendorAnswers(okJson("""
                {"reference": "{{jsonPath request.body '$.reference'}}", "status": "%s"}
                """.formatted(status)).withTransformers("response-template"));
    }

    private void vendorAnswers(ResponseDefinitionBuilder response) {
        vendor.stubFor(WireMock.post("/api/v1/payments").willReturn(response));
    }

    // The sender's balance is already reduced, as after reserve()
    private UUID insertPending(Duration nextAttemptIn) {
        UUID reference = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO transfers (reference, sender_id, receiver_id, amount, status,
                                       created_at, idempotency_key, next_attempt_at)
                VALUES (?, ?, ?, 100, 'PENDING', now(), ?, now() + make_interval(secs => ?))
                """, reference, sender, receiver, reference.toString(), nextAttemptIn.toSeconds());
        return reference;
    }

    private long createUser(String username) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO users (username, password_hash) VALUES (?, 'hash') RETURNING id", Long.class, username);
    }

    private String status(UUID reference) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM transfers WHERE reference = ?", String.class, reference);
    }

    private BigDecimal balance(long userId) {
        return jdbcTemplate.queryForObject("SELECT balance FROM users WHERE id = ?", BigDecimal.class, userId);
    }
}
