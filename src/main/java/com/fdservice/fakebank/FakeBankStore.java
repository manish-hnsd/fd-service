package com.fdservice.fakebank;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class FakeBankStore {

    private final ConcurrentHashMap<String, FakeBankRecord> transactions = new ConcurrentHashMap<>();
    private final AtomicLong accountSequence = new AtomicLong(9000001233L);
    private final AtomicInteger createCallCount = new AtomicInteger(0);
    private final AtomicInteger statusCallCount = new AtomicInteger(0);

    public Optional<FakeBankRecord> findByRef(String transactionRef) {
        statusCallCount.incrementAndGet();
        return Optional.ofNullable(transactions.get(transactionRef));
    }

    public boolean saveIfAbsent(FakeBankRecord record) {
        return transactions.putIfAbsent(record.transactionRef(), record) == null;
    }

    public String nextFdAccountNumber() {
        return "FD" + accountSequence.incrementAndGet();
    }

    public int incrementCreateCallCount() {
        return createCallCount.incrementAndGet();
    }

    public int getCreateCallCount() {
        return createCallCount.get();
    }

    public int getStatusCallCount() {
        return statusCallCount.get();
    }

    public void reset() {
        transactions.clear();
        accountSequence.set(9000001233L);
        createCallCount.set(0);
        statusCallCount.set(0);
    }
}
