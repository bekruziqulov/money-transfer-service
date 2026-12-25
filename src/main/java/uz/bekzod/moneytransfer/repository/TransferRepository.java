package uz.bekzod.moneytransfer.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {

    Optional<Transfer> findBySenderIdAndIdempotencyKey(long senderId, String idempotencyKey);

    /** Returns 0 if the transfer is already finished. */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE Transfer t SET t.status = :status WHERE t.reference = :reference AND t.status = PENDING")
    int finishPending(UUID reference, TransferStatus status);
}
