package com.fdservice.dto.bank;

public record BankCreateFdRequest(
        String transactionRef,
        String customerRef,
        String sourceAccount,
        long amount,
        int tenureMonths
) {
}
