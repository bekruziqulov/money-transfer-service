package uz.bekzod.moneytransfer.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateUserRequest(
        @NotNull(message = "is required")
        @Pattern(regexp = "[A-Za-z0-9_]{3,50}", message = "must be 3-50 letters, digits or underscores")
        String username,

        // BCrypt accepts at most 72 bytes
        @NotNull(message = "is required")
        @Size(min = 8, message = "must be at least 8 characters")
        @MaxBytes(72)
        String password) {
}
