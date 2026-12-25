package uz.bekzod.moneytransfer.service;

import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;

/** Finishes transfers left PENDING by a vendor failure or an application crash. */
@Component
public class TransferRetryJob {

    private static final Logger log = LoggerFactory.getLogger(TransferRetryJob.class);
    private static final int MAX_TRANSFERS_PER_RUN = 50;
    private static final int ATTEMPTS_TO_WARN = 10;

    private final TransferLedger ledger;
    private final TransferService transferService;

    public TransferRetryJob(TransferLedger ledger, TransferService transferService) {
        this.ledger = ledger;
        this.transferService = transferService;
    }

    // One by one, so a recovering vendor is not flooded
    @Scheduled(fixedDelay = 10, timeUnit = TimeUnit.SECONDS)
    public void retryPending() {
        for (int i = 0; i < MAX_TRANSFERS_PER_RUN; i++) {
            Optional<Transfer> due = ledger.claimNextDue();
            if (due.isEmpty()) {
                return;
            }
            retry(due.get());
        }
    }

    private void retry(Transfer transfer) {
        TransferStatus status = transferService.confirm(transfer).getStatus();
        if (status == TransferStatus.PENDING && transfer.getAttempts() >= ATTEMPTS_TO_WARN) {
            log.warn("Transfer {} is still PENDING after {} retries", transfer.getReference(), transfer.getAttempts());
        } else {
            log.info("Retried transfer {}: {}", transfer.getReference(), status);
        }
    }
}
