package com.fdservice.dto;

import java.util.List;

public record ErrorResponse(
        String reasonCode,
        String message,
        RejectType rejectType,
        String transactionRef,
        List<FieldErrorDetail> errors
) {
}
