package com.fdservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "bank")
public record BankProperties(String baseUrl,
                            int connectTimeoutMs,
                            int readTimeoutMs) {
}
