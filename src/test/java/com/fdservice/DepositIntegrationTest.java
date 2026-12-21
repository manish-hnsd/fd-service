package com.fdservice;

import com.fdservice.dto.CreateDepositRequest;
import com.fdservice.dto.DepositResponse;
import com.fdservice.dto.DepositStatus;
import com.fdservice.dto.ErrorResponse;
import com.fdservice.dto.RejectType;
import com.fdservice.fakebank.FakeBankStore;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ExtendWith(OutputCaptureExtension.class)
public class DepositIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private FakeBankStore fakeBankStore;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> 18080);
        registry.add("bank.base-url", () -> "http://localhost:18080/fake-bank");
        registry.add("bank.read-timeout-ms", () -> 2000);
        registry.add("bank.connect-timeout-ms", () -> 1000);
    }

    @BeforeEach
    void setUp() {
        fakeBankStore.reset();
        circuitBreakerRegistry.circuitBreaker("bankApi").reset();
    }

    private HttpHeaders headers(String clientId, String idempotencyKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (clientId != null) {
            headers.set("X-Client-Id", clientId);
        }
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return headers;
    }

    @Test
    @DisplayName("Scenario 1: Valid request (amount 25000) returns 200 SUCCESS with FD number and masked account")
    void scenario1_validDepositSuccess() {
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", "501234567890", BigDecimal.valueOf(25000), 12
        );

        ResponseEntity<DepositResponse> response = restTemplate.exchange(
                "/v1/deposits",
                HttpMethod.POST,
                new HttpEntity<>(request, headers("novio", "key-001")),
                DepositResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        DepositResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.transactionRef()).startsWith("FD").hasSize(20);
        assertThat(body.status()).isEqualTo(DepositStatus.SUCCESS);
        assertThat(body.fdAccountNumber()).isNotBlank();
        assertThat(body.reasonCode()).isNull();
        assertThat(body.maskedSourceAccount()).isEqualTo("XXXXXXXX7890");
        assertThat(fakeBankStore.getCreateCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Scenario 2: Duplicate request with same Idempotency-Key returns same 200 SUCCESS without calling bank create again")
    void scenario2_idempotentRetryReturnsExistingSuccessWithoutSecondCreate() {
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", "501234567890", BigDecimal.valueOf(25000), 12
        );
        HttpEntity<CreateDepositRequest> entity = new HttpEntity<>(request, headers("novio", "key-002"));

        ResponseEntity<DepositResponse> first = restTemplate.exchange("/v1/deposits", HttpMethod.POST, entity, DepositResponse.class);
        ResponseEntity<DepositResponse> second = restTemplate.exchange("/v1/deposits", HttpMethod.POST, entity, DepositResponse.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody()).isEqualTo(first.getBody());
        assertThat(fakeBankStore.getCreateCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Scenario 3: Amount 13 returns 200 FAILED with INSUFFICIENT_FUNDS and retry returns same result")
    void scenario3_businessRejectionInsufficientFunds() {
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", "501234567890", BigDecimal.valueOf(13), 12
        );
        HttpEntity<CreateDepositRequest> entity = new HttpEntity<>(request, headers("novio", "key-003"));

        ResponseEntity<DepositResponse> first = restTemplate.exchange("/v1/deposits", HttpMethod.POST, entity, DepositResponse.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody()).isNotNull();
        assertThat(first.getBody().status()).isEqualTo(DepositStatus.FAILED);
        assertThat(first.getBody().reasonCode()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(first.getBody().fdAccountNumber()).isNull();
        assertThat(first.getBody().maskedSourceAccount()).isEqualTo("XXXXXXXX7890");

        ResponseEntity<DepositResponse> retry = restTemplate.exchange("/v1/deposits", HttpMethod.POST, entity, DepositResponse.class);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody()).isEqualTo(first.getBody());
        assertThat(fakeBankStore.getCreateCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Scenarios 4 & 5: Amount 999 times out with 202 PENDING, and subsequent retry resolves to 200 SUCCESS without creating a second FD")
    void scenarios4And5_slowBankTimeoutThenSafeRetry() throws InterruptedException {
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", "501234567890", BigDecimal.valueOf(999), 12
        );
        HttpEntity<CreateDepositRequest> entity = new HttpEntity<>(request, headers("novio", "key-slow-999"));

        // Scenario 4: First call times out at 2s -> returns 202 PENDING
        ResponseEntity<DepositResponse> pendingResponse = restTemplate.exchange(
                "/v1/deposits", HttpMethod.POST, entity, DepositResponse.class
        );
        assertThat(pendingResponse.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(pendingResponse.getBody()).isNotNull();
        assertThat(pendingResponse.getBody().status()).isEqualTo(DepositStatus.PENDING);
        String txRef = pendingResponse.getBody().transactionRef();
        assertThat(txRef).startsWith("FD").hasSize(20);

        // Wait for fake bank's 5s sleep to complete (2s elapsed + ~3.2s wait)
        Thread.sleep(3500L);

        // Scenario 5: Retry with same Idempotency-Key finds SUCCESS via status API without calling create again
        ResponseEntity<DepositResponse> retryResponse = restTemplate.exchange(
                "/v1/deposits", HttpMethod.POST, entity, DepositResponse.class
        );
        assertThat(retryResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retryResponse.getBody()).isNotNull();
        assertThat(retryResponse.getBody().transactionRef()).isEqualTo(txRef);
        assertThat(retryResponse.getBody().status()).isEqualTo(DepositStatus.SUCCESS);
        assertThat(retryResponse.getBody().fdAccountNumber()).isNotBlank();
        assertThat(fakeBankStore.getCreateCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Scenario 6: Amount 500 (bank down) returns 503 BANK_UNAVAILABLE with SOFT rejectType")
    void scenario6_bankDownReturns503Soft() {
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", "501234567890", BigDecimal.valueOf(500), 12
        );

        ResponseEntity<ErrorResponse> response = restTemplate.exchange(
                "/v1/deposits",
                HttpMethod.POST,
                new HttpEntity<>(request, headers("novio", "key-500")),
                ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().reasonCode()).isEqualTo("BANK_UNAVAILABLE");
        assertThat(response.getBody().rejectType()).isEqualTo(RejectType.SOFT);
        assertThat(response.getBody().transactionRef()).startsWith("FD").hasSize(20);
    }

    @Test
    @DisplayName("Scenario 7: Bank down 5 times in a row opens Circuit Breaker; 6th request fails fast without hitting bank")
    void scenario7_circuitBreakerOpensAfter5ConsecutiveFailures() {
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", "501234567890", BigDecimal.valueOf(500), 12
        );

        for (int i = 1; i <= 5; i++) {
            ResponseEntity<ErrorResponse> res = restTemplate.exchange(
                    "/v1/deposits",
                    HttpMethod.POST,
                    new HttpEntity<>(request, headers("novio", "cb-fail-" + i)),
                    ErrorResponse.class
            );
            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }

        int callsAfter5Failures = fakeBankStore.getCreateCallCount();
        assertThat(callsAfter5Failures).isEqualTo(5);

        // 6th call should short-circuit immediately without calling bank
        ResponseEntity<ErrorResponse> fastFail = restTemplate.exchange(
                "/v1/deposits",
                HttpMethod.POST,
                new HttpEntity<>(request, headers("novio", "cb-fail-6")),
                ErrorResponse.class
        );

        assertThat(fastFail.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(fastFail.getBody()).isNotNull();
        assertThat(fastFail.getBody().reasonCode()).isEqualTo("BANK_UNAVAILABLE");
        assertThat(fastFail.getBody().rejectType()).isEqualTo(RejectType.SOFT);
        assertThat(fakeBankStore.getCreateCallCount()).isEqualTo(callsAfter5Failures);
    }

    @Test
    @DisplayName("Scenario 8: Invalid input (tenureMonths: 3) returns 400 with field error and HARD rejectType")
    void scenario8_invalidInputReturns400Hard() {
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", "501234567890", BigDecimal.valueOf(25000), 3
        );

        ResponseEntity<ErrorResponse> response = restTemplate.exchange(
                "/v1/deposits",
                HttpMethod.POST,
                new HttpEntity<>(request, headers("novio", "key-invalid-tenure")),
                ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().rejectType()).isEqualTo(RejectType.HARD);
        assertThat(response.getBody().errors()).hasSize(1);
        assertThat(response.getBody().errors().get(0).field()).isEqualTo("tenureMonths");
    }

    @Test
    @DisplayName("Scenario 9: Missing Idempotency-Key returns 400 HARD")
    void scenario9_missingIdempotencyKeyReturns400() {
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", "501234567890", BigDecimal.valueOf(25000), 12
        );

        ResponseEntity<ErrorResponse> response = restTemplate.exchange(
                "/v1/deposits",
                HttpMethod.POST,
                new HttpEntity<>(request, headers("novio", null)),
                ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().rejectType()).isEqualTo(RejectType.HARD);
    }

    @Test
    @DisplayName("Scenario 10: GET /v1/deposits/{ref} for unknown reference returns 404")
    void scenario10_unknownRefReturns404() {
        ResponseEntity<ErrorResponse> response = restTemplate.getForEntity(
                "/v1/deposits/FD000000000000000000",
                ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().reasonCode()).isEqualTo("NOT_FOUND");
    }

    @Test
    @DisplayName("Scenario 11: Logs contain single-line summary and never expose full sourceAccount")
    void scenario11_logsContainNoFullAccountNumber(CapturedOutput output) {
        String rawAccount = "501234567890";
        CreateDepositRequest request = new CreateDepositRequest(
                "CUST-1001", rawAccount, BigDecimal.valueOf(25000), 12
        );

        ResponseEntity<DepositResponse> response = restTemplate.exchange(
                "/v1/deposits",
                HttpMethod.POST,
                new HttpEntity<>(request, headers("novio", "key-log-check")),
                DepositResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String logs = output.getAll();
        assertThat(logs).doesNotContain(rawAccount);
        assertThat(logs).contains("transactionRef=" + response.getBody().transactionRef());
        assertThat(logs).contains("outcome=SUCCESS");
    }

    @Test
    @DisplayName("Bonus 2: Circuit breaker state is exposed on Actuator endpoint")
    void bonus2_actuatorExposesCircuitBreakerState() {
        ResponseEntity<String> actuatorResponse = restTemplate.getForEntity(
                "/actuator/circuitbreakers",
                String.class
        );

        assertThat(actuatorResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(actuatorResponse.getBody()).contains("circuitBreakers", "bankApi");
    }
}
