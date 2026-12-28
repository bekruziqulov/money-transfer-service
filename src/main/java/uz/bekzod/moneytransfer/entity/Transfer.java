package uz.bekzod.moneytransfer.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "transfers")
public class Transfer implements Persistable<UUID> {

    @Id
    private UUID reference;

    @Column(nullable = false)
    private Long senderId;

    @Column(nullable = false)
    private Long receiverId;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransferStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false, length = 64)
    private String idempotencyKey;

    @Column(nullable = false)
    private Instant nextAttemptAt;

    @Column(nullable = false)
    private int attempts;

    // Empty while PENDING
    private Instant finishedAt;

    // The id is set by us, so Spring Data cannot tell a new row by a null id
    @Transient
    private boolean isNew;

    protected Transfer() {
    }

    public Transfer(long senderId, long receiverId, BigDecimal amount, String idempotencyKey,
                    Instant createdAt, Instant nextAttemptAt) {
        this.reference = UUID.randomUUID();
        this.senderId = senderId;
        this.receiverId = receiverId;
        this.amount = amount;
        this.status = TransferStatus.PENDING;
        this.createdAt = createdAt;
        this.idempotencyKey = idempotencyKey;
        this.nextAttemptAt = nextAttemptAt;
        this.isNew = true;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        isNew = false;
    }

    @Override
    public UUID getId() {
        return reference;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public void registerAttempt(Instant nextAttemptAt) {
        this.attempts++;
        this.nextAttemptAt = nextAttemptAt;
    }

    public UUID getReference() {
        return reference;
    }

    public Long getSenderId() {
        return senderId;
    }

    public Long getReceiverId() {
        return receiverId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
