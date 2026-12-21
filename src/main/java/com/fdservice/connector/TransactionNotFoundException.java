package com.fdservice.connector;

public class TransactionNotFoundException extends RuntimeException {
    public TransactionNotFoundException(String transactionRef) {
        super("Transaction not found: " + transactionRef);
    }
}
