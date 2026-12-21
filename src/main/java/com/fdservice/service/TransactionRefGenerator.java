package com.fdservice.service;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
public class TransactionRefGenerator {
    private static final String PREFIX = "FD";
    private static final int HEX_CHARS_LENGTH = 18;

    public String generate(String clientId, String idempotencyKey) {
        String input = clientId + ":" + idempotencyKey;
        UUID uuid = UUID.nameUUIDFromBytes(input.getBytes(StandardCharsets.UTF_8));
        String hexWithoutDashes = uuid.toString().replace("-", "");
        return PREFIX + hexWithoutDashes.substring(0, HEX_CHARS_LENGTH);
    }
}
