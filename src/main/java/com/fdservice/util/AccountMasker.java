package com.fdservice.util;

public final class AccountMasker {

    private AccountMasker() {
    }

    public static String mask(String accountNumber) {
        if (accountNumber == null || accountNumber.isBlank()) {
            return null;
        }
        int length = accountNumber.length();
        if (length <= 4) {
            return "X".repeat(length);
        }
        return "X".repeat(length - 4) + accountNumber.substring(length - 4);
    }
}
