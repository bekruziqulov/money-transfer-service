package uz.bekzod.moneytransfer.exception;

import org.springframework.http.HttpStatus;

public class SelfTransferException extends ApiException {

    public SelfTransferException() {
        super(HttpStatus.BAD_REQUEST, "SELF_TRANSFER", "Sender and receiver must be different users");
    }
}
