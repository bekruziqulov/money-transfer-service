package uz.bekzod.moneytransfer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.OngoingStubbing;
import uz.bekzod.moneytransfer.client.VendorDecision;
import uz.bekzod.moneytransfer.dto.CreateTransferRequest;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;
import uz.bekzod.moneytransfer.exception.InsufficientFundsException;
import uz.bekzod.moneytransfer.exception.UserNotFoundException;
import uz.bekzod.moneytransfer.repository.TransferRepository;
import uz.bekzod.moneytransfer.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class TransferLedgerTests {

    private static final long SENDER = 1;
    private static final long RECEIVER = 2;
    private static final BigDecimal AMOUNT = new BigDecimal("100.00");

    @Mock
    private TransferRepository transferRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private TransferLedger ledger;

    private final Transfer transfer =
            new Transfer(SENDER, RECEIVER, AMOUNT, "key", Instant.EPOCH, Instant.EPOCH);

    @Test
    void reserve_whenBalanceIsEnough_thenDebitsSenderAndKeepsPending() {
        when(userRepository.existsById(RECEIVER)).thenReturn(true);
        when(transferRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(userRepository.debit(SENDER, AMOUNT)).thenReturn(1);

        Transfer reserved = ledger.reserve(SENDER, "key", new CreateTransferRequest(RECEIVER, new BigDecimal("100")));

        assertThat(reserved.getStatus()).isEqualTo(TransferStatus.PENDING);
        verify(userRepository, never()).credit(anyLong(), any());
    }

    @Test
    void reserve_whenBalanceIsTooLow_thenThrows() {
        when(userRepository.existsById(RECEIVER)).thenReturn(true);
        when(transferRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(userRepository.debit(SENDER, AMOUNT)).thenReturn(0);

        assertThatThrownBy(() -> ledger.reserve(SENDER, "key", new CreateTransferRequest(RECEIVER, AMOUNT)))
                .isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void reserve_whenReceiverDoesNotExist_thenTakesNoMoney() {
        when(userRepository.existsById(RECEIVER)).thenReturn(false);

        assertThatThrownBy(() -> ledger.reserve(SENDER, "key", new CreateTransferRequest(RECEIVER, AMOUNT)))
                .isInstanceOf(UserNotFoundException.class);
        verify(userRepository, never()).debit(anyLong(), any());
    }

    @Test
    void settle_whenApproved_thenCreditsReceiver() {
        whenFinished(TransferStatus.COMPLETED).thenReturn(1);
        when(transferRepository.findById(transfer.getReference())).thenReturn(Optional.of(transfer));

        ledger.settle(transfer.getReference(), VendorDecision.APPROVED);

        verify(userRepository).credit(RECEIVER, AMOUNT);
    }

    @ParameterizedTest
    @EnumSource(names = {"DECLINED", "INVALID_REQUEST"})
    void settle_whenNotApproved_thenReturnsMoneyToSender(VendorDecision decision) {
        whenFinished(TransferStatus.REJECTED).thenReturn(1);
        when(transferRepository.findById(transfer.getReference())).thenReturn(Optional.of(transfer));

        ledger.settle(transfer.getReference(), decision);

        verify(userRepository).credit(SENDER, AMOUNT);
    }

    @Test
    void settle_whenVendorAnswerIsUnknown_thenMovesNothing() {
        when(transferRepository.findById(transfer.getReference())).thenReturn(Optional.of(transfer));

        ledger.settle(transfer.getReference(), VendorDecision.UNKNOWN);

        verify(transferRepository, never()).finishPending(any(), any(), any());
        verify(userRepository, never()).credit(anyLong(), any());
    }

    @ParameterizedTest
    @CsvSource({"0, 30s", "1, 1m", "2, 2m", "6, 32m", "7, 1h", "1000, 1h"})
    void retryDelay_whenAttemptsGrow_thenDoublesUpToOneHour(int attempts, String expected) {
        assertThat(TransferLedger.retryDelay(attempts)).isEqualTo(Duration.parse("PT" + expected));
    }

    @Test
    void settle_whenTransferIsAlreadyFinished_thenMovesNothing() {
        whenFinished(TransferStatus.COMPLETED).thenReturn(0);
        when(transferRepository.findById(transfer.getReference())).thenReturn(Optional.of(transfer));

        ledger.settle(transfer.getReference(), VendorDecision.APPROVED);

        verify(userRepository, never()).credit(anyLong(), any());
    }

    private OngoingStubbing<Integer> whenFinished(TransferStatus status) {
        return when(transferRepository.finishPending(eq(transfer.getReference()), eq(status), any()));
    }
}
