package com.insuretech.claims.web;

import com.insuretech.claims.claims.ClaimNotFoundException;
import com.insuretech.claims.claims.StatusChangeExceptions;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ClaimNotFoundException.class)
    ResponseEntity<ApiError> notFound(ClaimNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError("CLAIM_NOT_FOUND", e.getMessage()));
    }

    @ExceptionHandler(com.insuretech.claims.notify.NotificationService.NotificationNotFoundException.class)
    ResponseEntity<ApiError> notificationNotFound(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("NOTIFICATION_NOT_FOUND", e.getMessage()));
    }

    @ExceptionHandler(com.insuretech.claims.notify.NotificationService.NotRetryableException.class)
    ResponseEntity<ApiError> notRetryable(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError("NOT_RETRYABLE", e.getMessage()));
    }

    @ExceptionHandler(com.insuretech.claims.alerts.AlertService.AlertNotFoundException.class)
    ResponseEntity<ApiError> alertNotFound(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError("ALERT_NOT_FOUND", e.getMessage()));
    }

    @ExceptionHandler(com.insuretech.claims.track.TrackService.TrackNotFoundException.class)
    ResponseEntity<ApiError> trackNotFound(RuntimeException e) {
        // JSON explicitly: the SSE endpoint is requested with Accept: text/event-stream
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(new ApiError("TRACKING_CODE_NOT_FOUND", e.getMessage()));
    }

    @ExceptionHandler(ActorRequiredException.class)
    ResponseEntity<ApiError> actorRequired(ActorRequiredException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ApiError("ACTOR_REQUIRED", e.getMessage()));
    }

    @ExceptionHandler(StatusChangeExceptions.InvalidTransitionException.class)
    ResponseEntity<ApiError> invalidTransition(StatusChangeExceptions.InvalidTransitionException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ApiError("INVALID_TRANSITION", e.getMessage()));
    }

    @ExceptionHandler(StatusChangeExceptions.NoteRequiredException.class)
    ResponseEntity<ApiError> noteRequired(StatusChangeExceptions.NoteRequiredException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new ApiError("NOTE_REQUIRED", e.getMessage()));
    }

    @ExceptionHandler(StatusChangeExceptions.UnknownStatusException.class)
    ResponseEntity<ApiError> unknownStatus(StatusChangeExceptions.UnknownStatusException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ApiError("UNKNOWN_STATUS", e.getMessage()));
    }

    @ExceptionHandler(StatusChangeExceptions.VersionConflictException.class)
    ResponseEntity<ApiError> conflict(StatusChangeExceptions.VersionConflictException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("VERSION_CONFLICT", e.getMessage(), e.current()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalid(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + " " + f.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new ApiError("VALIDATION_FAILED", message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError("MALFORMED_REQUEST", "The request body could not be read"));
    }
}
