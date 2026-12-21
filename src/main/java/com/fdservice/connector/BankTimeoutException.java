package com.fdservice.connector;

public class BankTimeoutException extends RuntimeException {
    public BankTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
