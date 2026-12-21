package com.fdservice.Exception;

import com.fdservice.connector.BankTimeoutException;
import com.fdservice.connector.BankUnavailableException;
import com.fdservice.connector.TransactionNotFoundException;
import com.fdservice.dto.ErrorResponse;
import com.fdservice.dto.FieldErrorDetail;
import com.fdservice.dto.RejectType;
import com.fdservice.filter.RequestLoggingFilter;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationErrors(
            MethodArgumentNotValidException ex,
            HttpServletRequest request
    ) {
        // Deduplicate so there is strictly one error per invalid field
        Map<String, String> fieldErrorMap = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            fieldErrorMap.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }

        List<FieldErrorDetail> errors = fieldErrorMap.entrySet().stream()
                .map(entry -> new FieldErrorDetail(entry.getKey(), entry.getValue()))
                .toList();

        setOutcome(request, "VALIDATION_ERROR");
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "VALIDATION_ERROR",
                "Invalid request payload",
                RejectType.HARD,
                extractTransactionRef(request),
                errors
        ));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolations(
            ConstraintViolationException ex,
            HttpServletRequest request
    ) {
        List<FieldErrorDetail> errors = new ArrayList<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            String path = violation.getPropertyPath().toString();
            String fieldName = path.contains(".") ? path.substring(path.lastIndexOf('.') + 1) : path;
            if ("idempotencyKey".equals(fieldName)) {
                fieldName = "Idempotency-Key";
            } else if ("clientId".equals(fieldName)) {
                fieldName = "X-Client-Id";
            }
            errors.add(new FieldErrorDetail(fieldName, violation.getMessage()));
        }

        setOutcome(request, "VALIDATION_ERROR");
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "VALIDATION_ERROR",
                "Missing or invalid request headers/parameters",
                RejectType.HARD,
                extractTransactionRef(request),
                errors
        ));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorResponse> handleMissingHeader(
            MissingRequestHeaderException ex,
            HttpServletRequest request
    ) {
        List<FieldErrorDetail> errors = List.of(
                new FieldErrorDetail(ex.getHeaderName(), ex.getHeaderName() + " header is required")
        );
        setOutcome(request, "VALIDATION_ERROR");
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "VALIDATION_ERROR",
                "Missing required header",
                RejectType.HARD,
                extractTransactionRef(request),
                errors
        ));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleMalformedBody(
            HttpMessageNotReadableException ex,
            HttpServletRequest request
    ) {
        setOutcome(request, "VALIDATION_ERROR");
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "VALIDATION_ERROR",
                "Malformed JSON request body",
                RejectType.HARD,
                extractTransactionRef(request),
                List.of()
        ));
    }

    @ExceptionHandler(TransactionNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(
            TransactionNotFoundException ex,
            HttpServletRequest request
    ) {
        setOutcome(request, "NOT_FOUND");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse(
                "NOT_FOUND",
                "Deposit transaction not found",
                RejectType.HARD,
                extractTransactionRef(request),
                List.of()
        ));
    }

    @ExceptionHandler({
            BankUnavailableException.class,
            BankTimeoutException.class,
            CallNotPermittedException.class
    })
    public ResponseEntity<ErrorResponse> handleBankUnavailable(
            Exception ex,
            HttpServletRequest request
    ) {
        setOutcome(request, "BANK_UNAVAILABLE");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ErrorResponse(
                "BANK_UNAVAILABLE",
                "Bank system is unavailable",
                RejectType.SOFT,
                extractTransactionRef(request),
                List.of()
        ));
    }

    private String extractTransactionRef(HttpServletRequest request) {
        Object attr = request.getAttribute(RequestLoggingFilter.ATTR_TRANSACTION_REF);
        return attr != null ? attr.toString() : null;
    }

    private void setOutcome(HttpServletRequest request, String outcome) {
        request.setAttribute(RequestLoggingFilter.ATTR_OUTCOME, outcome);
    }
}
