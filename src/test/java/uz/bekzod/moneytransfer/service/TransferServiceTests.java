package uz.bekzod.moneytransfer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.CannotCreateTransactionException;
import uz.bekzod.moneytransfer.client.VendorClient;
import uz.bekzod.moneytransfer.client.VendorDecision;
import uz.bekzod.moneytransfer.dto.CreateTransferRequest;
import uz.bekzod.moneytransfer.dto.HistoryItem;
import uz.bekzod.moneytransfer.dto.PageResponse;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;
import uz.bekzod.moneytransfer.exception.IdempotencyKeyReusedException;
import uz.bekzod.moneytransfer.exception.InvalidDateRangeException;
import uz.bekzod.moneytransfer.exception.SelfTransferException;
import uz.bekzod.moneytransfer.exception.TransferNotFoundException;
import uz.bekzod.moneytransfer.repository.TransferRepository;
import uz.bekzod.moneytransfer.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class TransferServiceTests {

    private static final long SENDER = 1;
    private static final long RECEIVER = 2;
    private static final long STRANGER = 3;
    private static final String KEY = "key";
    private static final BigDecimal AMOUNT = new BigDecimal("100.00");

    @Mock
    private TransferLedger ledger;

    @Mock
    private VendorClient vendorClient;

    @Mock
    private TransferRepository transferRepository;

    @Mock
    private UserRepository userRepository;

    private TransferService service;

    private final Transfer transfer = new Transfer(SENDER, RECEIVER, AMOUNT, KEY, Instant.EPOCH, Instant.EPOCH);
    private final CreateTransferRequest request = new CreateTransferRequest(RECEIVER, AMOUNT);

    @BeforeEach
    void createService() {
        service = new TransferService(
                ledger, vendorClient, transferRepository, userRepository, ZoneId.of("Asia/Tashkent"));
    }

    @ParameterizedTest
    @EnumSource(VendorDecision.class)
    void create_whenMoneyIsReserved_thenPassesVendorDecisionToLedger(VendorDecision decision) {
        when(ledger.reserve(SENDER, KEY, request)).thenReturn(transfer);
        when(vendorClient.confirm(transfer.getReference(), SENDER, RECEIVER, AMOUNT)).thenReturn(decision);
        when(ledger.settle(transfer.getReference(), decision)).thenReturn(transfer);

        TransferResult result = service.create(SENDER, KEY, request);

        assertThat(result.repeated()).isFalse();
        assertThat(result.transfer().reference()).isEqualTo(transfer.getReference());
    }

    @ParameterizedTest
    @MethodSource("databaseErrors")
    void create_whenVendorDecisionIsNotSaved_thenReturnsPending(RuntimeException error) {
        when(ledger.reserve(SENDER, KEY, request)).thenReturn(transfer);
        when(vendorClient.confirm(transfer.getReference(), SENDER, RECEIVER, AMOUNT))
                .thenReturn(VendorDecision.APPROVED);
        when(ledger.settle(transfer.getReference(), VendorDecision.APPROVED)).thenThrow(error);

        TransferResult result = service.create(SENDER, KEY, request);

        assertThat(result.repeated()).isFalse();
        assertThat(result.transfer().status()).isEqualTo(TransferStatus.PENDING);
    }

    private static Stream<RuntimeException> databaseErrors() {
        return Stream.of(new DataAccessResourceFailureException("connection lost"),
                new CannotCreateTransactionException("no connection"));
    }

    @Test
    void create_whenReceiverIsSender_thenThrowsBeforeTakingMoney() {
        assertThatThrownBy(() -> service.create(SENDER, KEY, new CreateTransferRequest(SENDER, AMOUNT)))
                .isInstanceOf(SelfTransferException.class);
        verifyNoInteractions(ledger, vendorClient);
    }

    @Test
    void create_whenKeyIsRepeated_thenReturnsFirstTransferWithoutVendor() {
        CreateTransferRequest sameAmount = new CreateTransferRequest(RECEIVER, new BigDecimal("100"));
        when(ledger.reserve(SENDER, KEY, sameAmount)).thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(transferRepository.findBySenderIdAndIdempotencyKey(SENDER, KEY)).thenReturn(Optional.of(transfer));

        TransferResult result = service.create(SENDER, KEY, sameAmount);

        assertThat(result.repeated()).isTrue();
        assertThat(result.transfer().reference()).isEqualTo(transfer.getReference());
        verifyNoInteractions(vendorClient);
    }

    @ParameterizedTest
    @CsvSource({"3, 100.00", "2, 100.01"})
    void create_whenKeyIsReusedForAnotherRequest_thenThrows(long receiver, BigDecimal amount) {
        CreateTransferRequest other = new CreateTransferRequest(receiver, amount);
        when(ledger.reserve(SENDER, KEY, other)).thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(transferRepository.findBySenderIdAndIdempotencyKey(SENDER, KEY)).thenReturn(Optional.of(transfer));

        assertThatThrownBy(() -> service.create(SENDER, KEY, other))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        verifyNoInteractions(vendorClient);
    }

    @Test
    void create_whenIntegrityErrorIsNotAboutKey_thenRethrowsIt() {
        DataIntegrityViolationException error = new DataIntegrityViolationException("another constraint");
        when(ledger.reserve(SENDER, KEY, request)).thenThrow(error);
        when(transferRepository.findBySenderIdAndIdempotencyKey(SENDER, KEY)).thenReturn(Optional.empty());
        when(userRepository.existsById(SENDER)).thenReturn(true);

        assertThatThrownBy(() -> service.create(SENDER, KEY, request)).isSameAs(error);
    }

    @Test
    void create_whenSenderIsNotInDatabase_thenRejectsToken() {
        when(ledger.reserve(SENDER, KEY, request)).thenThrow(new DataIntegrityViolationException("no such sender"));
        when(transferRepository.findBySenderIdAndIdempotencyKey(SENDER, KEY)).thenReturn(Optional.empty());
        when(userRepository.existsById(SENDER)).thenReturn(false);

        assertThatThrownBy(() -> service.create(SENDER, KEY, request)).isInstanceOf(AuthenticationException.class);
    }

    @ParameterizedTest
    @EnumSource(TransferStatus.class)
    void get_whenUserIsSender_thenReturnsTransferInAnyStatus(TransferStatus status) {
        UUID reference = saved(status);

        assertThat(service.get(reference, SENDER).status()).isEqualTo(status);
    }

    @Test
    void get_whenUserIsReceiverAndTransferIsCompleted_thenReturnsTransfer() {
        UUID reference = saved(TransferStatus.COMPLETED);

        assertThat(service.get(reference, RECEIVER).reference()).isEqualTo(reference);
    }

    @ParameterizedTest
    @EnumSource(names = {"PENDING", "REJECTED"})
    void get_whenUserIsReceiverAndMoneyHasNotArrived_thenDenies(TransferStatus status) {
        UUID reference = saved(status);

        assertThatThrownBy(() -> service.get(reference, RECEIVER)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void get_whenUserIsNotParticipant_thenDenies() {
        UUID reference = saved(TransferStatus.COMPLETED);

        assertThatThrownBy(() -> service.get(reference, STRANGER)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void get_whenTransferDoesNotExist_thenThrows() {
        UUID reference = UUID.randomUUID();
        when(transferRepository.findById(reference)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(reference, SENDER)).isInstanceOf(TransferNotFoundException.class);
    }

    @Test
    void history_whenOneDayIsAsked_thenSearchesFromTashkentMidnightToNextMidnight() {
        LocalDate day = LocalDate.of(2026, 12, 1);
        when(transferRepository.findHistory(RECEIVER, Instant.parse("2026-11-30T19:00:00Z"),
                Instant.parse("2026-12-01T19:00:00Z"), PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(transfer)));

        PageResponse<HistoryItem> page = service.history(RECEIVER, day, day, 0, 20);

        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.direction()).isEqualTo(HistoryItem.Direction.INCOMING);
            assertThat(item.counterpartyId()).isEqualTo(SENDER);
        });
    }

    @Test
    void history_whenFromIsAfterTo_thenThrowsWithoutQuery() {
        LocalDate from = LocalDate.of(2026, 12, 2);

        assertThatThrownBy(() -> service.history(SENDER, from, from.minusDays(1), 0, 20))
                .isInstanceOf(InvalidDateRangeException.class);
        verifyNoInteractions(transferRepository);
    }

    private UUID saved(TransferStatus status) {
        ReflectionTestUtils.setField(transfer, "status", status);
        when(transferRepository.findById(transfer.getReference())).thenReturn(Optional.of(transfer));
        return transfer.getReference();
    }
}
