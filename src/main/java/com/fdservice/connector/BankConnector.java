package com.fdservice.connector;

import com.fdservice.dto.bank.BankCreateFdRequest;
import com.fdservice.dto.bank.BankTransactionResponse;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.util.Optional;

@Component
public class BankConnector {

    private final RestClient bankRestClient;

    public BankConnector(RestClient bankRestClient) {
        this.bankRestClient = bankRestClient;
    }

    /**
     * Checks transaction status at the bank.
     * Protected by CircuitBreaker and retried once on connection/timeout failures.
     */
    @CircuitBreaker(name = "bankApi")
    @Retry(name = "bankStatusRead")
    public Optional<BankTransactionResponse> getTransactionStatus(String transactionRef) {
        try {
            BankTransactionResponse response = bankRestClient.get()
                    .uri("/transactions/{transactionRef}", transactionRef)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(BankTransactionResponse.class);
            return Optional.ofNullable(response);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) {
                return Optional.empty();
            }
            throw new BankUnavailableException("Unexpected client error from bank status API: " + e.getStatusCode(), e);
        } catch (HttpServerErrorException e) {
            throw new BankUnavailableException("Bank status API returned 5xx: " + e.getStatusCode(), e);
        } catch (RestClientException e) {
            if (isTimeout(e)) {
                throw new BankTimeoutException("Bank status API timed out", e);
            }
            throw new BankUnavailableException("Bank status API connection failure", e);
        }
    }

    /**
     * Calls bank FD creation API.
     * NEVER retried automatically because it moves money.
     * Protected by CircuitBreaker.
     */
    @CircuitBreaker(name = "bankApi")
    public BankTransactionResponse createFixedDeposit(BankCreateFdRequest request) {
        try {
            return bankRestClient.post()
                    .uri("/fd")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(BankTransactionResponse.class);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.CONFLICT) {
                return getTransactionStatus(request.transactionRef())
                        .orElseThrow(() -> new BankUnavailableException("Bank reported 409 conflict but status not found", e));
            }
            throw new BankUnavailableException("Bank create FD rejected with client error: " + e.getStatusCode(), e);
        } catch (HttpServerErrorException e) {
            throw new BankUnavailableException("Bank create FD failed with status: " + e.getStatusCode(), e);
        } catch (RestClientException e) {
            if (isTimeout(e)) {
                throw new BankTimeoutException("Bank create FD timed out", e);
            }
            throw new BankUnavailableException("Bank create FD connection failure", e);
        }
    }

    private boolean isTimeout(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SocketTimeoutException) {
                return true;
            }
            String msg = current.getMessage();
            if (msg != null && msg.toLowerCase().contains("timed out")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}