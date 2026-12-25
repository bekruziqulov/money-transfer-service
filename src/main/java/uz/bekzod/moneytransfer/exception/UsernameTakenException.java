package uz.bekzod.moneytransfer.exception;

import org.springframework.http.HttpStatus;

public class UsernameTakenException extends ApiException {

    public UsernameTakenException(String username) {
        super(HttpStatus.CONFLICT, "USERNAME_TAKEN", "Username '%s' is already taken".formatted(username));
    }
}
