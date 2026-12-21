package com.fdservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
public class BankClientConfig {

    @Bean
    public RestClient bankRestClient(BankProperties bankProperties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(bankProperties.connectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(bankProperties.readTimeoutMs()));

        return RestClient.builder()
                .baseUrl(bankProperties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

}
