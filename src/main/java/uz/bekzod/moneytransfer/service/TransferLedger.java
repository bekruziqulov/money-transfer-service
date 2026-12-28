package uz.bekzod.moneytransfer.service;

import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.bekzod.moneytransfer.client.VendorDecision;
import uz.bekzod.moneytransfer.dto.CreateTransferRequest;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;
import uz.bekzod.moneytransfer.exception.InsufficientFundsException;
import uz.bekzod.moneytransfer.exception.TransferNotFoundException;
import uz.bekzod.moneytransfer.exception.UserNotFoundException;
import uz.bekzod.moneytransfer.repository.TransferRepository;
import uz.bekzod.moneytransfer.repository.UserRepository;

/** Short transactions that move money. The vendor is never called from here. */
@Service
public class TransferLedger {

    private static final int MONEY_SCALE = 2;
    // Longer than the vendor timeout, so the retry job skips transfers still in progress
    private static final Duration FIRST_RETRY_DELAY = Duration.ofSeconds(30);
    private static final Duration MAX_RETRY_DELAY = Duration.ofHours(1);

    private final TransferRepository transferRepository;
    private final UserRepository userRepository;

    public TransferLedger(TransferRepository transferRepository, UserRepository userRepository) {
        this.transferRepository = transferRepository;
        this.userRepository = userRepository;
    }

    /** Takes the amount from the sender and saves a PENDING transfer. */
    @Transactional
    public Transfer reserve(long senderId, String idempotencyKey, CreateTransferRequest request) {
        if (!userRepository.existsById(request.receiverId())) {
            throw new UserNotFoundException(request.receiverId());
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        // Insert first: a repeated key must fail as a duplicate, not as insufficient funds
        Transfer transfer = transferRepository.saveAndFlush(new Transfer(
                senderId, request.receiverId(), request.amount().setScale(MONEY_SCALE, RoundingMode.UNNECESSARY),
                idempotencyKey, now, now.plus(FIRST_RETRY_DELAY)));
        if (userRepository.debit(senderId, transfer.getAmount()) == 0) {
            throw new InsufficientFundsException();
        }
        return transfer;
    }

    /**
     * Picks one PENDING transfer to ask the vendor about again. The next attempt is scheduled
     * before the call, so no other instance takes the same transfer.
     */
    @Transactional
    public Optional<Transfer> claimNextDue() {
        Instant now = Instant.now();
        Optional<Transfer> due = transferRepository.lockNextDue(now);
        due.ifPresent(transfer -> transfer.registerAttempt(now.plus(retryDelay(transfer.getAttempts() + 1))));
        return due;
    }

    // 30 seconds, then 1, 2, 4... minutes, at most 1 hour
    static Duration retryDelay(int attempts) {
        Duration delay = FIRST_RETRY_DELAY;
        for (int i = 0; i < attempts && delay.compareTo(MAX_RETRY_DELAY) < 0; i++) {
            delay = delay.multipliedBy(2);
        }
        return delay.compareTo(MAX_RETRY_DELAY) < 0 ? delay : MAX_RETRY_DELAY;
    }

    /** Applies the vendor decision. Safe to repeat: money moves only while the transfer is PENDING. */
    @Transactional
    public Transfer settle(UUID reference, VendorDecision decision) {
        TransferStatus status = switch (decision) {
            case APPROVED -> TransferStatus.COMPLETED;
            case DECLINED, INVALID_REQUEST -> TransferStatus.REJECTED;
            case UNKNOWN -> TransferStatus.PENDING;
        };
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        boolean finished = status != TransferStatus.PENDING
                && transferRepository.finishPending(reference, status, now) == 1;
        Transfer transfer = transferRepository.findById(reference)
                .orElseThrow(() -> new TransferNotFoundException(reference));
        if (finished) {
            long creditedUserId = status == TransferStatus.COMPLETED
                    ? transfer.getReceiverId() : transfer.getSenderId();
            userRepository.credit(creditedUserId, transfer.getAmount());
        }
        return transfer;
    }
}
