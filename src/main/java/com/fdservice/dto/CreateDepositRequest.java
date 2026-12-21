package com.fdservice.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record CreateDepositRequest(
        @NotBlank(message = "customerRef is required")
        String customerRef,

        @NotBlank(message = "sourceAccount is required")
        @Pattern(regexp = "^[0-9]{9,18}$", message = "sourceAccount must be 9 to 18 digits")
        String sourceAccount,

        @NotNull(message = "amount is required")
        @Digits(integer = 15, fraction = 0, message = "amount must be a whole number")
        BigDecimal amount,

        @NotNull(message = "tenureMonths is required")
        @Min(value = 6, message = "tenureMonths must be between 6 and 60")
        @Max(value = 60, message = "tenureMonths must be between 6 and 60")
        Integer tenureMonths
) {
}
