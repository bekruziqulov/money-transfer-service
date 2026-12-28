package uz.bekzod.moneytransfer.exception;

import org.springframework.http.HttpStatus;

public class InvalidDateRangeException extends ApiException {

    public InvalidDateRangeException() {
        super(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE",
                "'from' must not be after 'to', and both must be in the years 1 to 9999");
    }
}
