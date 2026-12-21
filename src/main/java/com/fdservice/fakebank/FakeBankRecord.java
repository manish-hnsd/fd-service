package com.fdservice.fakebank;

public record FakeBankRecord(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason,
        String sourceAccount
) {

}
