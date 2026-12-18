package com.cinebook.booking;

import com.cinebook.auth.AuthErrors.ErrorBody;
import java.sql.SQLException;
import org.springframework.dao.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = BookingController.class)
class BookingErrors {
    static class Failure extends RuntimeException {
        final int status;
        Failure(int status, String code) { super(code); this.status = status; }
    }
    static Failure invalid() { return new Failure(400, "VALIDATION_ERROR"); }

    @ExceptionHandler(Failure.class)
    ResponseEntity<ErrorBody> failure(Failure e) {
        return ResponseEntity.status(e.status).body(new ErrorBody(e.getMessage(),
                e.getMessage().replace('_', ' ').toLowerCase(java.util.Locale.ROOT) + "."));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> malformed() { return failure(invalid()); }

    @ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class})
    ResponseEntity<ErrorBody> database(RuntimeException e) {
        boolean transientFailure = e instanceof TransientDataAccessException ||
                e instanceof CannotGetJdbcConnectionException || e instanceof CannotCreateTransactionException;
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (!(cause instanceof SQLException first)) continue;
            for (SQLException sql = first; sql != null; sql = sql.getNextException()) {
                Failure business = switch (sql.getErrorCode()) {
                    case 51001 -> new Failure(403,"ACCESS_DENIED");
                    case 51002 -> invalid();
                    case 51007 -> new Failure(404,"SHOWTIME_NOT_FOUND");
                    case 51008 -> new Failure(404,"CUSTOMER_NOT_FOUND");
                    case 51009 -> new Failure(409,"SHOWTIME_STARTED");
                    case 51010 -> new Failure(409,"SHOWTIME_CANCELLED");
                    case 51011 -> new Failure(400,"INVALID_SEAT_SELECTION");
                    case 51012 -> new Failure(409,"SEAT_UNAVAILABLE");
                    case 51013 -> new Failure(400,"PAYMENT_FAILED");
                    case 51014 -> new Failure(404,"BOOKING_NOT_FOUND");
                    case 51015 -> new Failure(409,"BOOKING_ALREADY_CANCELLED");
                    case 51016 -> new Failure(409,"CANCELLATION_DEADLINE_PASSED");
                    default -> null;
                };
                if (business != null) return failure(business);
                transientFailure |= sql.getErrorCode() == 51099 || sql.getErrorCode() == 1205 ||
                        sql.getErrorCode() == 1222 || sql instanceof java.sql.SQLTransientException ||
                        (sql.getSQLState() != null && sql.getSQLState().startsWith("08"));
            }
        }
        return failure(transientFailure ? new Failure(503,"SERVICE_UNAVAILABLE") : new Failure(500,"INTERNAL_ERROR"));
    }
}
