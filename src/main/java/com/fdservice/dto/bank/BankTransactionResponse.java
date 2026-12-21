package com.fdservice.dto.bank;

public record BankTransactionResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason,
        String sourceAccount
) {
}
