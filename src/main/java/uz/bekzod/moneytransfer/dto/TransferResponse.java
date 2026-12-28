package uz.bekzod.moneytransfer.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import uz.bekzod.moneytransfer.entity.Transfer;
import uz.bekzod.moneytransfer.entity.TransferStatus;

public record TransferResponse(
        UUID reference, Long senderId, Long receiverId, BigDecimal amount, TransferStatus status,
        Instant createdAt, Instant finishedAt) {

    public static TransferResponse from(Transfer transfer) {
        return new TransferResponse(transfer.getReference(), transfer.getSenderId(), transfer.getReceiverId(),
                transfer.getAmount(), transfer.getStatus(), transfer.getCreatedAt(), transfer.getFinishedAt());
    }
}
