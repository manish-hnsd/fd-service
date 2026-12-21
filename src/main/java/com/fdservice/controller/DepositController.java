package com.fdservice.controller;

import com.fdservice.dto.CreateDepositRequest;
import com.fdservice.dto.DepositResponse;
import com.fdservice.dto.DepositStatus;
import com.fdservice.filter.RequestLoggingFilter;
import com.fdservice.service.DepositService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/deposits")
@Validated
public class DepositController {
    private final DepositService depositService;

    public DepositController(DepositService depositService) {
        this.depositService = depositService;
    }

    @PostMapping
    public ResponseEntity<DepositResponse> createDeposit(
            @RequestHeader(value = "Idempotency-Key", required = false)
            @NotBlank(message = "Idempotency-Key header is required") String idempotencyKey,
            @RequestHeader(value = "X-Client-Id", required = false)
            @NotBlank(message = "X-Client-Id header is required") String clientId,
            @Valid @RequestBody CreateDepositRequest request,
            HttpServletRequest httpRequest
    ) {
        String transactionRef = depositService.computeTransactionRef(clientId, idempotencyKey);
        httpRequest.setAttribute(RequestLoggingFilter.ATTR_TRANSACTION_REF, transactionRef);

        DepositResponse response = depositService.createDeposit(clientId, idempotencyKey, request);
        httpRequest.setAttribute(RequestLoggingFilter.ATTR_OUTCOME, response.status().name());

        if (response.status() == DepositStatus.PENDING) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
        }
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{transactionRef}")
    public ResponseEntity<DepositResponse> getDepositStatus(
            @PathVariable String transactionRef,
            HttpServletRequest httpRequest
    ) {
        httpRequest.setAttribute(RequestLoggingFilter.ATTR_TRANSACTION_REF, transactionRef);

        DepositResponse response = depositService.getDepositStatus(transactionRef);
        httpRequest.setAttribute(RequestLoggingFilter.ATTR_OUTCOME, response.status().name());

        return ResponseEntity.ok(response);
    }
}
