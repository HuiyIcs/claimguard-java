package com.claimguard.web;

import com.claimguard.service.exception.ClaimConflictException;
import com.claimguard.service.exception.ReviewInProgressException;
import com.claimguard.service.exception.ClaimNotFoundException;
import com.claimguard.service.exception.ConcurrencyConflictException;
import com.claimguard.service.exception.IdempotencyConflictException;
import com.claimguard.service.exception.InvalidStateTransitionException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ReviewInProgressException.class)
    public ResponseEntity<ApiError> reviewing(ReviewInProgressException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("review_in_progress", exception.getMessage()));
    }

    @ExceptionHandler(ClaimNotFoundException.class)
    public ResponseEntity<ApiError> notFound(ClaimNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("claim_not_found", exception.getMessage()));
    }

    @ExceptionHandler({
            ClaimConflictException.class,
            IdempotencyConflictException.class,
            ConcurrencyConflictException.class,
            InvalidStateTransitionException.class
    })
    public ResponseEntity<ApiError> conflict(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("conflict", exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest()
                .body(new ApiError("bad_request", exception.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException exception) {
        return ResponseEntity.badRequest()
                .body(new ApiError("invalid_json", "request body is not valid JSON"));
    }
}
