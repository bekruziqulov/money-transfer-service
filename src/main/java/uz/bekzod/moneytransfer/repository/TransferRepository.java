package uz.bekzod.moneytransfer.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {

    Optional<Transfer> findBySenderIdAndIdempotencyKey(long senderId, String idempotencyKey);

    /**
     * Senders see every status by creation time, receivers only money that has arrived,
     * by the time of arrival.
     */
    @Query("""
            SELECT t FROM Transfer t
            WHERE (t.senderId = :userId AND t.createdAt >= :from AND t.createdAt < :to)
               OR (t.receiverId = :userId AND t.status = COMPLETED
                   AND t.finishedAt >= :from AND t.finishedAt < :to)
            ORDER BY CASE WHEN t.senderId = :userId THEN t.createdAt ELSE t.finishedAt END DESC, t.reference
            """)
    Page<Transfer> findHistory(long userId, Instant from, Instant to, Pageable pageable);

    /** Locks one due transfer. Rows locked by another instance are skipped. */
    @Query(value = """
            SELECT reference, sender_id, receiver_id, amount, status, created_at,
                   idempotency_key, next_attempt_at, attempts, finished_at
            FROM transfers
            WHERE status = 'PENDING' AND next_attempt_at <= :now
            ORDER BY next_attempt_at
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Transfer> lockNextDue(Instant now);

    /** Returns 0 if the transfer is already finished. */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE Transfer t SET t.status = :status, t.finishedAt = :finishedAt
            WHERE t.reference = :reference AND t.status = PENDING
            """)
    int finishPending(UUID reference, TransferStatus status, Instant finishedAt);
}
