package com.fdservice.service;

import com.fdservice.Exception.InvalidDepositRequestException;
import com.fdservice.connector.BankConnector;
import com.fdservice.connector.BankTimeoutException;
import com.fdservice.connector.TransactionNotFoundException;
import com.fdservice.dto.CreateDepositRequest;
import com.fdservice.dto.DepositResponse;
import com.fdservice.dto.DepositStatus;
import com.fdservice.dto.bank.BankCreateFdRequest;
import com.fdservice.dto.bank.BankTransactionResponse;
import com.fdservice.util.AccountMasker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

@Service
public class DepositService {

    private final TransactionRefGenerator refGenerator;
    private final BankConnector bankConnector;
    private final long minAmount;

    public DepositService(
            TransactionRefGenerator refGenerator,
            BankConnector bankConnector,
            @Value("${deposit.min-amount:10}") long minAmount
    ) {
        this.refGenerator = refGenerator;
        this.bankConnector = bankConnector;
        this.minAmount = minAmount;
    }

    public String computeTransactionRef(String clientId, String idempotencyKey) {
        return refGenerator.generate(clientId, idempotencyKey);
    }

    public DepositResponse createDeposit(String clientId, String idempotencyKey, CreateDepositRequest request) {
        if (request.amount().compareTo(BigDecimal.valueOf(minAmount)) < 0) {
            throw new InvalidDepositRequestException("amount", "amount must be at least " + minAmount);
        }

        String transactionRef = refGenerator.generate(clientId, idempotencyKey);
        String maskedAccount = AccountMasker.mask(request.sourceAccount());

        // Checking bank status first so retries never trigger a second create
        Optional<BankTransactionResponse> existing = bankConnector.getTransactionStatus(transactionRef);
        if (existing.isPresent()) {
            return mapBankResponse(existing.get(), maskedAccount);
        }

        // If Not found at bank -> invoke create once (never auto-retry)
        BankCreateFdRequest bankRequest = new BankCreateFdRequest(
                transactionRef,
                request.customerRef(),
                request.sourceAccount(),
                request.amount().longValueExact(),
                request.tenureMonths()
        );

        try {
            BankTransactionResponse created = bankConnector.createFixedDeposit(bankRequest);
            return mapBankResponse(created, maskedAccount);
        } catch (BankTimeoutException timeoutEx) {
            return new DepositResponse(
                    transactionRef,
                    DepositStatus.PENDING,
                    null,
                    null,
                    maskedAccount
            );
        }
    }

    public DepositResponse getDepositStatus(String transactionRef) {
        BankTransactionResponse bankResponse = bankConnector.getTransactionStatus(transactionRef)
                .orElseThrow(() -> new TransactionNotFoundException(transactionRef));

        String maskedAccount = AccountMasker.mask(bankResponse.sourceAccount());
        return mapBankResponse(bankResponse, maskedAccount);
    }

    private DepositResponse mapBankResponse(BankTransactionResponse bankResponse, String fallbackMaskedAccount) {
        DepositStatus status = DepositStatus.valueOf(bankResponse.status().toUpperCase());
        String maskedAccount = bankResponse.sourceAccount() != null
                ? AccountMasker.mask(bankResponse.sourceAccount())
                : fallbackMaskedAccount;

        return new DepositResponse(
                bankResponse.transactionRef(),
                status,
                bankResponse.fdAccountNumber(),
                bankResponse.reason(),
                maskedAccount
        );
    }
}