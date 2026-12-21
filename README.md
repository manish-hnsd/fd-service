# Fixed Deposit Service (`fd-service`)

A resilient Spring Boot microservice for opening and checking Fixed Deposits against an upstream bank API. It enforces deterministic idempotency, safe timeout handling without duplicate transactions, circuit breaking, input validation, structured error responses, and PII-masked request logging.

### Tech Stack
- **Java 17** / **Spring Boot 3**
- **Spring Web (`RestClient`)** for upstream HTTP calls
- **Jakarta Validation** for request and header validation
- **Resilience4j** for CircuitBreaker and Retry
- **JUnit 5 & Mockito** for unit and integration testing

## Prerequisites
- Java 17 or newer installed and available on `PATH`
- Maven Wrapper (`.\mvnw.cmd` on Windows) — no global Maven install required

## How to Run

### Start the Application
```bash
# Windows PowerShell
.\mvnw.cmd spring-boot:run
```
The service starts on `http://localhost:8080`. Actuator endpoints are exposed under `http://localhost:8080/actuator` (including `/actuator/circuitbreakers`).

### Run the Test Suite
```bash
# Windows PowerShell
.\mvnw.cmd test
```

## Sample `curl` Calls

### Scenario 1 — Normal FD Creation (`200 SUCCESS`)
Creates a new Fixed Deposit with a valid payload and returns `200 OK` with a masked source account number.

```bash
curl -i -X POST "http://localhost:8080/v1/deposits" \
  -H "Content-Type: application/json" \
  -H "X-Client-Id: novio" \
  -H "Idempotency-Key: req-normal-001" \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":25000,"tenureMonths":12}'
```

**Expected response (`200 OK`):**
```json
{
  "transactionRef": "FD843a64fdd5cb3b6ab0",
  "status": "SUCCESS",
  "fdAccountNumber": "FD9000001234",
  "reasonCode": null,
  "maskedSourceAccount": "XXXXXXXX7890"
}
```

### Scenario 4 — Slow Bank Timeout (`202 PENDING`)
Amount `999` triggers the fake bank to record the FD as `SUCCESS` first and then sleep 5 seconds before responding. The service's 2-second read timeout aborts the wait, does **not** retry `POST /fake-bank/fd`, and returns `202 Accepted` with `status: PENDING`.

```bash
curl -i -X POST "http://localhost:8080/v1/deposits" \
  -H "Content-Type: application/json" \
  -H "X-Client-Id: novio" \
  -H "Idempotency-Key: req-slow-999" \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":999,"tenureMonths":12}'
```

**Expected response (`202 Accepted` after ~2s):**
```json
{
  "transactionRef": "FDc54727d535ed39d9af",
  "status": "PENDING",
  "fdAccountNumber": null,
  "reasonCode": null,
  "maskedSourceAccount": "XXXXXXXX7890"
}
```

### Scenario 5 — Safe Retry After Timeout (`200 SUCCESS`, No Duplicate FD)
Wait ~4 seconds for the fake bank's 5-second sleep to complete, then resend the exact same Scenario 4 request with the same `X-Client-Id` and `Idempotency-Key`. The service recomputes the same deterministic `transactionRef`, queries `GET /fake-bank/transactions/{transactionRef}` first, finds the committed `SUCCESS` record, and returns `200 OK` without calling `POST /fake-bank/fd` again.

```bash
curl -i -X POST "http://localhost:8080/v1/deposits" \
  -H "Content-Type: application/json" \
  -H "X-Client-Id: novio" \
  -H "Idempotency-Key: req-slow-999" \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":999,"tenureMonths":12}'
```

**Expected response (`200 OK`):**
```json
{
  "transactionRef": "FDc54727d535ed39d9af",
  "status": "SUCCESS",
  "fdAccountNumber": "FD9000001234",
  "reasonCode": null,
  "maskedSourceAccount": "XXXXXXXX7890"
}
```

### Check Circuit Breaker State
```bash
curl -s "http://localhost:8080/actuator/circuitbreakers"
```

---

## Fake Bank Test Triggers
| Amount | Fake Bank Behavior |
|---|---|
| `13` | Business rejection: `200 OK` with `status: FAILED`, `reason: INSUFFICIENT_FUNDS` (recorded) |
| `500` | Bank down: `503 Service Unavailable`, nothing recorded |
| `999` | Slow bank: records `SUCCESS` first, then sleeps 5 seconds before answering |
| Any other valid amount | Normal `200 OK` with `status: SUCCESS` |

---

## Assumptions
- **In-memory store:** No database is used; the fake bank stores processed transactions in memory, so restarting the app clears all state.
- **Stateless idempotency:** `TransactionRefGenerator` derives a deterministic 20-character `FD...` reference from `X-Client-Id` and `Idempotency-Key`, allowing `fd-service` to check the bank's status API before calling `POST /fake-bank/fd`.
- **Concurrent duplicate requests:** If two identical requests arrive simultaneously and both see `404` on the initial status check, the fake bank rejects the second `POST` with `409 Conflict` (`DUPLICATE_TRANSACTION`). `BankConnector` catches the `409` and re-queries `GET /fake-bank/transactions/{ref}` to return the winning transaction's result. In production, a distributed lock or unique DB constraint would be added.