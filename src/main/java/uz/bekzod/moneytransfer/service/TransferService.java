package uz.bekzod.moneytransfer.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import uz.bekzod.moneytransfer.client.VendorClient;
import uz.bekzod.moneytransfer.client.VendorDecision;
import uz.bekzod.moneytransfer.dto.CreateTransferRequest;
import uz.bekzod.moneytransfer.dto.HistoryItem;
import uz.bekzod.moneytransfer.dto.PageResponse;
import uz.bekzod.moneytransfer.dto.TransferResponse;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;
import uz.bekzod.moneytransfer.exception.IdempotencyKeyReusedException;
import uz.bekzod.moneytransfer.exception.InvalidDateRangeException;
import uz.bekzod.moneytransfer.exception.SelfTransferException;
import uz.bekzod.moneytransfer.exception.TransferNotFoundException;
import uz.bekzod.moneytransfer.repository.TransferRepository;
import uz.bekzod.moneytransfer.repository.UserRepository;

@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);
    // PostgreSQL fails on dates far outside these years
    private static final int MIN_YEAR = 1;
    private static final int MAX_YEAR = 9999;

    private final TransferLedger ledger;
    private final VendorClient vendorClient;
    private final TransferRepository transferRepository;
    private final UserRepository userRepository;
    private final ZoneId historyZone;

    public TransferService(TransferLedger ledger, VendorClient vendorClient, TransferRepository transferRepository,
                           UserRepository userRepository, @Value("${history.time-zone}") ZoneId historyZone) {
        this.ledger = ledger;
        this.vendorClient = vendorClient;
        this.transferRepository = transferRepository;
        this.userRepository = userRepository;
        this.historyZone = historyZone;
    }

    // Not transactional: no connection or lock is held while the vendor answers
    public TransferResult create(long senderId, String idempotencyKey, CreateTransferRequest request) {
        if (request.receiverId() == senderId) {
            throw new SelfTransferException();
        }
        Transfer transfer;
        try {
            transfer = ledger.reserve(senderId, idempotencyKey, request);
        } catch (DataIntegrityViolationException e) {
            Optional<Transfer> existing = transferRepository.findBySenderIdAndIdempotencyKey(senderId, idempotencyKey);
            if (existing.isPresent()) {
                return repeated(existing.get(), request);
            }
            // The token is still valid, but its user is no longer in the database
            if (!userRepository.existsById(senderId)) {
                throw new InvalidBearerTokenException("User %d does not exist".formatted(senderId));
            }
            throw e;
        }
        return new TransferResult(TransferResponse.from(confirm(transfer)), false);
    }

    /** Asks the vendor and applies the answer. The transfer stays PENDING if the answer is unclear or not saved. */
    Transfer confirm(Transfer transfer) {
        VendorDecision decision = vendorClient.confirm(transfer.getReference(),
                transfer.getSenderId(), transfer.getReceiverId(), transfer.getAmount());
        try {
            return ledger.settle(transfer.getReference(), decision);
        } catch (DataAccessException | TransactionException e) {
            // The money is already reserved, so this is not an error for the client: the job will finish the transfer
            log.error("Vendor decision {} for transfer {} is not saved", decision, transfer.getReference(), e);
            return transfer;
        }
    }

    public TransferResponse get(UUID reference, long userId) {
        Transfer transfer = transferRepository.findById(reference)
                .orElseThrow(() -> new TransferNotFoundException(reference));
        if (!isVisibleTo(transfer, userId)) {
            throw new AccessDeniedException("User %d cannot read transfer %s".formatted(userId, reference));
        }
        return TransferResponse.from(transfer);
    }

    /**
     * Returns the user's transfers, newest first. Both dates are included. Outgoing transfers are
     * dated by creation, incoming ones by when the money arrived.
     */
    public PageResponse<HistoryItem> history(long userId, LocalDate from, LocalDate to, int page, int size) {
        if (from.isAfter(to) || from.getYear() < MIN_YEAR || to.getYear() > MAX_YEAR) {
            throw new InvalidDateRangeException();
        }
        Instant start = from.atStartOfDay(historyZone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(historyZone).toInstant();
        return PageResponse.from(transferRepository.findHistory(userId, start, end, PageRequest.of(page, size))
                .map(transfer -> HistoryItem.from(transfer, userId)));
    }

    private static TransferResult repeated(Transfer existing, CreateTransferRequest request) {
        boolean sameRequest = existing.getReceiverId().equals(request.receiverId())
                && existing.getAmount().compareTo(request.amount()) == 0;
        if (!sameRequest) {
            throw new IdempotencyKeyReusedException();
        }
        return new TransferResult(TransferResponse.from(existing), true);
    }

    // The receiver sees a transfer only after the money has arrived
    private static boolean isVisibleTo(Transfer transfer, long userId) {
        return transfer.getSenderId() == userId
                || transfer.getReceiverId() == userId && transfer.getStatus() == TransferStatus.COMPLETED;
    }
}
