package uz.bekzod.moneytransfer.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;

/** A transfer as one of its two participants sees it. */
public record HistoryItem(
        UUID reference, Direction direction, Long counterpartyId, BigDecimal amount,
        TransferStatus status, Instant createdAt, Instant finishedAt) {

    public enum Direction { OUTGOING, INCOMING }

    public static HistoryItem from(Transfer transfer, long userId) {
        boolean outgoing = transfer.getSenderId() == userId;
        return new HistoryItem(
                transfer.getReference(),
                outgoing ? Direction.OUTGOING : Direction.INCOMING,
                outgoing ? transfer.getReceiverId() : transfer.getSenderId(),
                transfer.getAmount(), transfer.getStatus(), transfer.getCreatedAt(), transfer.getFinishedAt());
    }
}
