package uz.bekzod.moneytransfer.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public record CreateTransferRequest(
        @NotNull(message = "is required")
        Long receiverId,

        // PostgreSQL would silently round extra decimals
        @NotNull(message = "is required")
        @Positive(message = "must be greater than 0")
        @Digits(integer = 17, fraction = 2, message = "must have at most 17 integer and 2 decimal digits")
        BigDecimal amount) {
}
