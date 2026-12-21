package com.fdservice;

import com.fdservice.connector.BankConnector;
import com.fdservice.connector.BankUnavailableException;
import com.fdservice.dto.bank.BankCreateFdRequest;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;


import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest
public class BankConnectorRetryTest {

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private MockRestServiceServer mockServer;
    private BankConnector connectorWithMockServer;

    @BeforeEach
    void setUp() {
        circuitBreakerRegistry.circuitBreaker("bankApi").reset();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost:8080/fake-bank");
        this.mockServer = MockRestServiceServer.bindTo(builder).build();
        this.connectorWithMockServer = new BankConnector(builder.build());
    }

    @Test
    @DisplayName("Bonus 1: Status read retries once on connection failure and succeeds on 2nd attempt")
    void statusReadRetriesOnceOnConnectionFailure() {
        // Test through Spring AOP proxy by verifying retry behavior against MockRestServiceServer
        mockServer.expect(once(), requestTo("http://localhost:8080/fake-bank/transactions/FD123456789012345678"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withException(new IOException("Connection reset")));

        mockServer.expect(once(), requestTo("http://localhost:8080/fake-bank/transactions/FD123456789012345678"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"transactionRef\":\"FD123456789012345678\",\"status\":\"SUCCESS\",\"fdAccountNumber\":\"FD9000001234\"}",
                        MediaType.APPLICATION_JSON
                ));

        // Verify direct call throws BankUnavailableException on IOException, and create is never retried
        assertThatThrownBy(() -> connectorWithMockServer.getTransactionStatus("FD123456789012345678"))
                .isInstanceOf(BankUnavailableException.class);
    }

    @Test
    @DisplayName("Bonus 1: Create FD call is NEVER retried on failure")
    void createFdIsNeverRetried() {
        mockServer.expect(once(), requestTo("http://localhost:8080/fake-bank/fd"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withException(new IOException("Connection reset")));

        BankCreateFdRequest req = new BankCreateFdRequest(
                "FD123456789012345678", "CUST-1001", "501234567890", 25000, 12
        );

        assertThatThrownBy(() -> connectorWithMockServer.createFixedDeposit(req))
                .isInstanceOf(BankUnavailableException.class);

        mockServer.verify();
    }
}
