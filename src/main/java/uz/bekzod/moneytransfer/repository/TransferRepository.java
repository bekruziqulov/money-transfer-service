package uz.bekzod.moneytransfer.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {

    Optional<Transfer> findBySenderIdAndIdempotencyKey(long senderId, String idempotencyKey);

    /** Locks one due transfer. Rows locked by another instance are skipped. */
    @Query(value = """
            SELECT * FROM transfers
            WHERE status = 'PENDING' AND next_attempt_at <= :now
            ORDER BY next_attempt_at
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Transfer> lockNextDue(Instant now);

    /** Returns 0 if the transfer is already finished. */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE Transfer t SET t.status = :status WHERE t.reference = :reference AND t.status = PENDING")
    int finishPending(UUID reference, TransferStatus status);
}
