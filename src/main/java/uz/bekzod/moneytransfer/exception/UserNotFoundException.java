package uz.bekzod.moneytransfer.exception;

import org.springframework.http.HttpStatus;

public class UserNotFoundException extends ApiException {

    public UserNotFoundException(long id) {
        super(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User %d not found".formatted(id));
    }
}
