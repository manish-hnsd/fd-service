package com.fdservice.fakebank;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;

@RestController
@RequestMapping("/fake-bank")
public class FakeBankController {

    private final FakeBankStore store;

    public FakeBankController(FakeBankStore store) {
        this.store = store;
    }

    public record CreateFdPayload(
            String transactionRef,
            String customerRef,
            String sourceAccount,
            long amount,
            int tenureMonths
    ) {
    }

    @PostMapping("/fd")
    public ResponseEntity<?> createFd(@RequestBody CreateFdPayload payload) throws InterruptedException {
        store.incrementCreateCallCount();

        // Trigger: 500 -> Bank is down: 503, nothing recorded
        if (payload.amount() == 500L) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new FakeBankErrorResponse("SERVICE_UNAVAILABLE"));
        }

        // Trigger: 13 -> Business rejection: 200 with status FAILED, reason INSUFFICIENT_FUNDS (recorded)
        if (payload.amount() == 13L) {
            FakeBankRecord failedRecord = new FakeBankRecord(
                    payload.transactionRef(),
                    "FAILED",
                    null,
                    "INSUFFICIENT_FUNDS",
                    payload.sourceAccount()
            );
            if (!store.saveIfAbsent(failedRecord)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(new FakeBankErrorResponse("DUPLICATE_TRANSACTION"));
            }
            return ResponseEntity.ok(failedRecord);
        }

        // Normal or Slow (999) success record
        FakeBankRecord successRecord = new FakeBankRecord(
                payload.transactionRef(),
                "SUCCESS",
                store.nextFdAccountNumber(),
                null,
                payload.sourceAccount()
        );

        if (!store.saveIfAbsent(successRecord)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new FakeBankErrorResponse("DUPLICATE_TRANSACTION"));
        }

        // Trigger: 999 -> Records FD as SUCCESS first, then waits 5 seconds before answering
        if (payload.amount() == 999L) {
            Thread.sleep(5000L);
        }

        return ResponseEntity.ok(successRecord);
    }

    @GetMapping("/transactions/{transactionRef}")
    public ResponseEntity<?> getTransaction(@PathVariable String transactionRef) {
        Optional<FakeBankRecord> found = store.findByRef(transactionRef);
        if (found.isPresent()) {
            return ResponseEntity.ok(found.get());
        }
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new FakeBankErrorResponse("NOT_FOUND"));
    }
}
