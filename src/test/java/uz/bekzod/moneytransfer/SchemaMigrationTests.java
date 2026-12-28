package uz.bekzod.moneytransfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class SchemaMigrationTests {

    private static final BigDecimal AMOUNT = new BigDecimal("100.00");
    private static final String PENDING = "PENDING";
    private static final String KEY = "key-1";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long senderId;
    private long receiverId;

    @BeforeEach
    void createUsers() {
        senderId = insertUser("sender");
        receiverId = insertUser("receiver");
    }

    @Test
    void should_startWithoutTestData_when_defaultLocationsAreUsed() {
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM users WHERE username = 'ali'", Long.class)).isZero();
    }

    @Test
    void should_setZeroBalance_when_userIsCreated() {
        BigDecimal balance = jdbcTemplate.queryForObject(
                "SELECT balance FROM users WHERE id = ?", BigDecimal.class, senderId);

        assertThat(balance).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void should_rejectUser_when_usernameIsTaken() {
        assertViolates("uq_users_username", () -> insertUser("sender"));
    }

    @Test
    void should_rejectUpdate_when_balanceBecomesNegative() {
        assertViolates("ck_users_balance_not_negative",
                () -> jdbcTemplate.update("UPDATE users SET balance = balance - 0.01 WHERE id = ?", senderId));
    }

    @Test
    void should_rejectTransfer_when_amountIsZero() {
        assertViolates("ck_transfers_amount_positive",
                () -> insertTransfer(senderId, receiverId, BigDecimal.ZERO, PENDING, KEY));
    }

    @Test
    void should_rejectTransfer_when_statusIsUnknown() {
        assertViolates("ck_transfers_status",
                () -> insertTransfer(senderId, receiverId, AMOUNT, "CANCELLED", KEY));
    }

    @Test
    void should_rejectTransfer_when_senderIsReceiver() {
        assertViolates("ck_transfers_not_to_self",
                () -> insertTransfer(senderId, senderId, AMOUNT, PENDING, KEY));
    }

    @Test
    void should_rejectTransfer_when_receiverDoesNotExist() {
        assertViolates("fk_transfers_receiver",
                () -> insertTransfer(senderId, -1, AMOUNT, PENDING, KEY));
    }

    @Test
    void should_rejectTransfer_when_senderRepeatsIdempotencyKey() {
        insertTransfer(senderId, receiverId, AMOUNT, PENDING, KEY);

        assertViolates("uq_transfers_sender_idempotency_key",
                () -> insertTransfer(senderId, receiverId, AMOUNT, PENDING, KEY));
    }

    @Test
    void should_acceptTransfer_when_anotherSenderUsesSameIdempotencyKey() {
        insertTransfer(senderId, receiverId, AMOUNT, PENDING, KEY);
        insertTransfer(receiverId, senderId, AMOUNT, PENDING, KEY);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transfers WHERE sender_id IN (?, ?)", Long.class, senderId, receiverId))
                .isEqualTo(2);
    }

    @Test
    void should_rejectUpdate_when_transferIsFinishedWithoutFinishTime() {
        insertTransfer(senderId, receiverId, AMOUNT, PENDING, KEY);

        assertViolates("ck_transfers_finished_at_only_when_finished",
                () -> jdbcTemplate.update("UPDATE transfers SET status = 'COMPLETED'"));
    }

    @Test
    void should_rejectUpdate_when_pendingTransferGetsFinishTime() {
        insertTransfer(senderId, receiverId, AMOUNT, PENDING, KEY);

        assertViolates("ck_transfers_finished_at_only_when_finished",
                () -> jdbcTemplate.update("UPDATE transfers SET finished_at = now()"));
    }

    private void assertViolates(String constraint, Runnable statement) {
        assertThatThrownBy(statement::run)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private long insertUser(String username) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO users (username, password_hash) VALUES (?, 'hash') RETURNING id", Long.class, username);
    }

    private void insertTransfer(long sender, long receiver, BigDecimal amount, String status, String key) {
        jdbcTemplate.update("""
                INSERT INTO transfers (reference, sender_id, receiver_id, amount, status,
                                       created_at, idempotency_key, next_attempt_at, finished_at)
                VALUES (?, ?, ?, ?, ?, now(), ?, now(), CASE WHEN ? = 'PENDING' THEN NULL ELSE now() END)
                """, UUID.randomUUID(), sender, receiver, amount, status, key, status);
    }
}
