package uz.bekzod.moneytransfer.exception;

import java.util.UUID;
import org.springframework.http.HttpStatus;

public class TransferNotFoundException extends ApiException {

    public TransferNotFoundException(UUID reference) {
        super(HttpStatus.NOT_FOUND, "TRANSFER_NOT_FOUND", "Transfer %s not found".formatted(reference));
    }
}
