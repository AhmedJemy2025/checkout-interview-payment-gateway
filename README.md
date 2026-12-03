# Payment Gateway

A payment gateway API that lets merchants process card payments through an acquiring bank and
retrieve previously made payments. The acquiring bank is simulated with Mountebank.

- **Process a payment** — `POST /payments` returns `Authorized`, `Declined`, `Rejected`
  (invalid request, bank not called), or `Failed` (bank unavailable, outcome unknown; the payment
  is stored so it can be reconciled).
- **Retrieve a payment** — `GET /payments/{id}` returns the stored payment with only the last four
  card digits.

## Contents

- [Running the project](#running-the-project)
- [API](#api)
- [Architecture](#architecture)
- [Design decisions and assumptions](#design-decisions-and-assumptions)
- [Card data handling](#card-data-handling)
- [Idempotency](#idempotency)
- [Observability](#observability)
- [Testing](#testing)
- [Future work](#future-work)

## Running the project

### Requirements

- JDK 17 (Gradle 8.2.1 does not run on newer JDKs — make sure `JAVA_HOME` points to 17)
- Docker (Docker Desktop, or Colima: `colima start`)

### Start

```bash
docker compose up -d     # bank simulator on :8080
./gradlew bootRun        # gateway on :8090
```

- Swagger UI: http://localhost:8090/swagger-ui/index.html
- Health: http://localhost:8090/actuator/health

### Test

```bash
./gradlew test e2eTest   # everything
./gradlew test           # unit, integration and API tests; no Docker needed
./gradlew e2eTest        # end-to-end against the real bank simulator container (needs Docker)
```

Reports: `build/reports/tests/test/index.html` and `build/reports/tests/e2eTest/index.html`.

`e2eTest` uses Testcontainers to start the same Mountebank image and imposter configuration as
`docker-compose.yml`, so `docker compose up` is not needed. If Docker is unavailable the e2e tests
are **skipped, not failed** — check the e2eTest report shows 5 passed. With **Colima**, point
Testcontainers at its socket (one-time setup):

```bash
echo "docker.host=unix://$HOME/.colima/default/docker.sock" >> ~/.testcontainers.properties
echo 'export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock' >> ~/.zshrc
```

To run the tests from IntelliJ, open a new terminal or restart IntelliJ after this so it sees the
variable, or add `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` under
**Environment variables** in the test run configuration.

### Bank simulator test cards

The simulator's response depends on the last digit of the card number:

| Last digit | Simulator | Gateway response |
|---|---|---|
| 1, 3, 5, 7, 9 | 200 authorized | `200` `Authorized` |
| 2, 4, 6, 8 | 200 not authorized | `200` `Declined` |
| 0 | 503 | `502` `Failed` |

## API

All JSON uses `snake_case`.

### `POST /payments`

| Header | Required | Purpose |
|---|---|---|
| `Idempotency-Key` | No | Makes retries safe — see [Idempotency](#idempotency) |
| `X-Request-Id` | No | Correlation id for logs; generated if absent, always echoed back |

Request:

```json
{
  "card_number": "2222405343248877",
  "expiry_month": 4,
  "expiry_year": 2030,
  "currency": "GBP",
  "amount": 100,
  "cvv": "123"
}
```

`amount` is in the currency's minor unit (`1050` = £10.50).

**200 — Authorized / Declined**

```json
{
  "id": "c80b0035-fa97-4cad-9148-cb6cce483241",
  "status": "Authorized",
  "card_number_last_four": "8877",
  "expiry_month": 4,
  "expiry_year": 2030,
  "currency": "GBP",
  "amount": 100
}
```

**400 — Rejected** (nothing stored, bank not called; all errors reported at once)

```json
{
  "status": "Rejected",
  "errors": ["card has expired", "currency JPY is not supported"]
}
```

**502 — Failed** (bank unavailable; payment stored so it can be reconciled)

```json
{
  "id": "c4d8f406-c3ff-4bda-9b98-e42d11a33233",
  "status": "Failed",
  "message": "Acquiring bank unavailable"
}
```

### `GET /payments/{id}`

**200** — same body as a successful `POST` (status `Authorized`, `Declined`, or `Failed`).
**404** — `{"message": "Payment not found"}` (also for ids that are not UUIDs).

### Response codes

| Code | When |
|---|---|
| 200 | Payment processed (Authorized or Declined), or retrieved |
| 400 | Rejected: validation failed, malformed JSON, wrong JSON types |
| 404 | Unknown payment id |
| 409 | A request with the same `Idempotency-Key` is still in progress |
| 422 | `Idempotency-Key` reused with a different request |
| 502 | Bank unavailable (5xx, timeout, or connection failure); payment stored as `Failed` |

### Validation rules

| Field | Rules |
|---|---|
| `card_number` | Required, string, 14–19 characters, digits only |
| `expiry_month` | Required, integer 1–12 |
| `expiry_year` | Required, integer; month + year must not be before the current month (UTC) |
| `currency` | Required, 3 characters, one of the configured currencies (default `USD`, `GBP`, `EUR`) |
| `amount` | Required, integer greater than 0 |
| `cvv` | Required, string, 3–4 characters, digits only |

JSON types are strict: `"expiry_month": "4"`, `"amount": 10.99` and `"card_number": 2222…` (number
instead of string) are rejected rather than silently coerced.

## Architecture

```
Merchant
  │
  ▼
CorrelationIdFilter ─── X-Request-Id → MDC (every log line) → response header
  │
  ▼
PaymentGatewayController ── HTTP mapping; @Valid runs all validation
  │  ├─ required fields ──── @NotNull / @NotBlank on PaymentRequest
  │  └─ @ValidPaymentRequest ─ PaymentRequestValidator (PaymentProperties, Clock)
  │                         CommonExceptionHandler: 400 Rejected / 404 / 409 / 422 / 500 / 502 Failed
  ▼
PaymentGatewayService ───── orchestration of a valid request
  ├─ IdempotencyStore + RequestFingerprint ── replay / mismatch / in-progress
  ├─ AcquiringBankClient ◀── BankSimulatorClient (RestTemplate, configured timeouts)
  ├─ PaymentsRepository ───────────────────── in-memory ConcurrentHashMap<UUID, Payment>
  └─ PaymentMetrics ───────────────────────── Micrometer counters and timers
```

| Package | Responsibility |
|---|---|
| `controller` | Endpoints; converts service results to HTTP |
| `exception` | Domain exceptions and their HTTP mapping |
| `service` | Idempotency → call bank → store → respond |
| `validation` | Semantic request rules and the `@ValidPaymentRequest` constraint that applies them |
| `client` | Bank wire format and error translation, behind the `AcquiringBankClient` interface |
| `repository` | Payment storage |
| `idempotency` | Safe retries |
| `filter`, `metrics` | Observability |
| `configuration` | `PaymentProperties`, `RestTemplate`, `Clock`, strict JSON |

### Configuration

`src/main/resources/application.properties`:

```properties
payment.supported-currencies=USD,GBP,EUR
payment.bank.url=http://localhost:8080
payment.bank.connect-timeout=2s
payment.bank.read-timeout=5s
```

Any property can be overridden with an environment variable, e.g.
`PAYMENT_SUPPORTEDCURRENCIES=USD,GBP,EUR,JPY`. Startup fails fast if a currency is not a valid
ISO 4217 code or the bank URL is missing.

## Design decisions and assumptions

**API contract**

- The merchant API follows the spec's fields (`expiry_month`, `expiry_year`); converting to the
  bank's single `expiry_date` (`MM/yyyy`) is the bank client's job, so the merchant API does not
  change if the bank does.
- `snake_case` everywhere, for requests and responses. The sample code mixed conventions.
- Authorized and Declined both return `200`: a decline is a valid business outcome, not an HTTP
  error.
- `POST` and `GET` return the same response shape (`PaymentResponse`).

**Statuses**

- **Rejected** payments are not stored and get no id — the spec says no payment is created.
- **Failed** is an addition beyond the spec's `Authorized`/`Declined`. When the bank returns 5xx
  or times out, the outcome is unknown; reporting `Declined` would be wrong and the shopper may
  even have been charged. The payment is stored as `Failed` and its id returned with a `502` so
  the merchant can reconcile. This is a deliberate deviation from the spec.
- A bank `400`, empty or unreadable response after our own validation passed indicates a gateway
  bug, so it surfaces as a `500`, not as a decline. This assumes the bank honours its contract: a
  `200` with a broken body is not treated as an unknown outcome, so no `Failed` payment is stored
  for it. Any unexpected error returns `500 {"message": "Internal server error"}` with no internal
  details; the stack trace is logged.

**Validation**

- All validation runs at the controller boundary through `@Valid` (Bean Validation,
  `spring-boot-starter-validation`), before the service is called. Required fields are
  `@NotNull`/`@NotBlank` on `PaymentRequest`, so they also show as required in Swagger. The
  semantic rules (format, ranges, expiry, supported currency) live in `PaymentRequestValidator`
  and are plugged in through a class-level `@ValidPaymentRequest` constraint.
- Missing fields and semantic errors are reported together in a single response. The service
  assumes a valid request and contains no validation.
- Rule messages can contain request values, so they are escaped before being handed to Bean
  Validation, which would otherwise interpret `{...}` and `${...}` in them.
- A card is valid through the end of its expiry month: `04/2026` is accepted throughout April
  2026. Expiry is compared in UTC via an injected `Clock`.
- Currency codes are case-sensitive (`gbp` is rejected, not normalised).
- `amount` must be greater than 0.
- A blank string counts as missing.
- No Luhn check: not required by the spec, and simulator test cards may not pass it.

**Amounts and precision**

Amounts are integers in minor units and are passed to the bank unchanged; the gateway never
rounds. Currency precision (`JPY` 0, `GBP` 2, `KWD` 3 decimal places) is therefore irrelevant to
the gateway today; it would matter only for rules in major units (limits, FX), where
`Currency.getDefaultFractionDigits()` would be used. `Integer` is used to match the spec and
simulator; production should use `long`, since `Integer.MAX_VALUE` is only ~$85k in VND.

**Bank integration**

- Synchronous HTTP call; the simulator offers no callbacks, refunds or voids.
- Timeouts: 2s connect, 5s read (the sample used 10s for both).
- No automatic retries or failover to another bank: after a timeout the first bank may already
  have authorized the payment, so retrying risks charging the shopper twice.

**Storage**

The provided in-memory repository is kept, switched to `ConcurrentHashMap` for thread safety. Data
is lost on restart.

**Fixes to the sample code**

The sample request stored the card number as `int cardNumberLastFour` and the CVV as `int` (losing
leading zeros, and 19-digit numbers overflow), formatted expiry as `4/2025` instead of `04/2025`,
stored HTTP response objects in the repository, used a non-thread-safe `HashMap`, mapped every
error to "Page not found", and `@RestController("api")` set a bean name rather than a path.

## Card data handling

- The full card number and CVV exist only in memory for the duration of the request. They are
  never stored, logged, or returned.
- `Payment` (what is stored) has no field for the card number or CVV — a test asserts this on the
  record's structure, so adding one fails the build.
- `toString()` on request objects masks the card number (`************8877`) and CVV (`***`).
- Error responses for malformed JSON name only the field, never the value (Jackson's own messages
  include the rejected value, which could be a card number).
- The bank's `authorization_code` is stored for future refunds/voids but never returned.
- Tests capture log output and assert that card numbers and CVVs never appear.

## Idempotency

Optional `Idempotency-Key` header on `POST /payments`, in any format the merchant chooses.

| Situation | Response |
|---|---|
| New key | Processed normally; key recorded with the payment id |
| Same key, same request, completed | Original response (including `502 Failed`), `Idempotent-Replayed: true`, bank **not** called again |
| Same key, different request | `422` |
| Same key, first request still running | `409` |
| Request rejected, or unexpected error | Key released — the merchant can fix the request and retry with it |
| No header | Normal processing, no deduplication |

- **Fingerprint**: HMAC-SHA256 of card number, expiry, currency and amount. A plain hash of a
  card number can be brute-forced, so the HMAC key is random, generated at startup and held only
  in memory — no secret to configure or leak. The **CVV is excluded**, since PCI DSS forbids
  storing it in any form after authorization; a retry differing only by CVV counts as the same
  request.
- **Failed payments are replayed, not retried**, for the same double-charge reason as above.
- `X-Request-Id` identifies an *attempt* (new on each retry), `Idempotency-Key` identifies an
  *operation* (same on each retry). They are deliberately separate: proxies often regenerate
  request ids, which would silently defeat deduplication.
- Limitations: keys never expire, are global (no merchant scoping), and are lost on restart.

## Observability

**Logs** — every line carries the request id (`INFO [demo-req-001] …`):

| Event | Level |
|---|---|
| Payment processed (id, status, currency, amount) | INFO |
| Payment rejected (error messages / field names only) | WARN |
| Bank unavailable (payment id, bank status) | ERROR |
| Payment replayed, not found | INFO |

The `X-Request-Id` header is accepted only if it matches `[A-Za-z0-9-]{1,64}`, otherwise a UUID is
generated, preventing log injection.

**Metrics** — Micrometer, in memory, via Spring Boot Actuator. Only `health` (without details)
and `metrics` are exposed.

| Metric | Tags |
|---|---|
| `payments.processed` (counter) | `status`: `authorized`, `declined`, `failed` |
| `bank.request.duration` (timer) | `outcome`: `authorized`, `declined`, `unavailable`, `error` |

Actuator also records `http.server.requests`, `http.client.requests` (bank calls), JVM and
`logback.events` metrics. Tags only take fixed values — never ids, amounts or card data.
Idempotent replays are not counted.

Rejected requests are not payments, so they are not in `payments.processed`; its total is the
number of payments that reached a final status. They are still visible as `400`s in the
built-in `http.server.requests` metric, and each one is logged at WARN with its errors.

```bash
curl localhost:8090/actuator/metrics/payments.processed                         # total
curl "localhost:8090/actuator/metrics/payments.processed?tag=status:authorized"
curl localhost:8090/actuator/metrics/bank.request.duration
curl "localhost:8090/actuator/metrics/http.server.requests?tag=uri:/payments&tag=status:400"  # rejected
```

Useful ratios: approval rate = authorized / (authorized + declined); bank failure rate = failed /
(authorized + declined + failed). Counters are cumulative since startup; rates over time windows
need a monitoring backend (see future work).

## Testing

Written test-first. 176 tests:

| Level | Tests | Share | Command |
|---|---|---|---|
| End-to-end (real bank simulator container) | 5 | 3% | `./gradlew e2eTest` |
| API (full application, bank client mocked) | 31 | 18% | `./gradlew test` |
| Integration (single component with real framework pieces) | 20 | 11% | `./gradlew test` |
| Unit | 120 | 68% | `./gradlew test` |

| Test | Scope |
|---|---|
| `PaymentRequestTest`, `PaymentTest`, `PaymentResponseTest`, `PaymentStatusTest` | JSON mapping, leading zeros, masking, no card data stored or exposed |
| `PaymentPropertiesTest` | Configuration binding and fail-fast startup |
| `PaymentRequestValidatorTest` | Every rule and boundary (13/14/19/20 digits, month 0/1/12/13, current vs last month, …) with a fixed clock |
| `PaymentRequestConstraintValidatorTest` | Each rule error becomes its own violation; template syntax in messages is not interpreted |
| `BankSimulatorClientTest` | Exact JSON sent to the bank; authorized/declined/503/500/timeout/connection refused/400/empty/unreadable, via `MockRestServiceServer` |
| `PaymentsRepositoryTest` | Storage, concurrent writes |
| `PaymentGatewayServiceTest` | Orchestration with a mocked bank; no card data in logs; metrics; idempotency |
| `IdempotencyStoreTest`, `RequestFingerprintTest` | Reservation outcomes, 50-thread race on one key, fingerprint properties |
| `CorrelationIdFilterTest` | Header reuse/generation, injection attempts, MDC cleanup |
| `PaymentGatewayControllerTest` | Full application with only the bank client mocked: status codes, response bodies, required fields, strict JSON, idempotency headers |
| `ActuatorEndpointsTest` | Health and metrics exposed; `env`, `heapdump`, etc. not exposed |
| `BankSimulatorE2ETest` | Gateway over real HTTP against the Mountebank simulator: authorized, declined, failed (503), rejected, idempotent replay |

## Future work

- **Persistent storage** (database) for payments and idempotency keys, with key expiry (e.g.
  24h) and merchant scoping, shared across instances (e.g. Redis). With durable storage, save the
  payment as `Pending` before calling the bank and update it with the outcome afterwards, so a
  crash mid-call leaves a record to reconcile. Today the payment is written once, after the bank
  responds: with in-memory storage a crash loses every payment anyway, so a `Pending` record
  would add nothing.
- **Authentication and merchant accounts**; payments scoped per merchant.
- **Tokenization**: a hosted card-capture form sends card data straight to a vault and the
  merchant pays with a token, keeping merchants out of PCI scope.
- **Reconciliation** for `Failed` payments, plus void, capture and refund using the stored
  authorization code.
- **Multiple acquirers** behind `AcquiringBankClient`, with routing and failover only on errors
  that prove the payment was not processed (never on timeouts).
- **Observability**: Prometheus/Grafana for rates and alerting (approval-rate drops, bank error
  rate and latency), structured JSON logs, OpenTelemetry tracing.
- `long` amounts; structured validation errors (`{field, message}`) for easier client handling.
