# Money transfer service

REST API for money transfers between users. Every transfer is confirmed by an external vendor and goes
through only if the vendor approves it.

Java 21, Spring Boot 4, PostgreSQL 18, Flyway, Spring Security (JWT), Testcontainers, WireMock.

## Run

Only Docker is needed:

```bash
docker compose up --build
```

This starts the application, PostgreSQL and a stub of the vendor. The API is at http://localhost:8090 and
Swagger UI is at http://localhost:8090/swagger-ui.html.

If port 8090 is busy, choose another one: `APP_PORT=18090 docker compose up --build`
(PowerShell: `$env:APP_PORT=18090; docker compose up --build`).

`docker compose down` stops everything, `docker compose down -v` also deletes the data.

### Test data

There is no endpoint to add money, so the starting balances come from the test data. Docker Compose loads it,
a plain start of the application does not.

| Id | Username | Password      | Balance      |
|----|----------|---------------|--------------|
| 1  | `ali`    | `password123` | 1 000 000.00 |
| 2  | `vali`   | `password123` | 500 000.00   |
| 3  | `gani`   | `password123` | 50 000.00    |

### Vendor stub

The answer of the stub depends on the amount, so every case can be tried by hand:

| Amount    | Vendor answer                                   | Transfer                                        |
|-----------|-------------------------------------------------|-------------------------------------------------|
| `402`     | `DECLINED`                                      | `REJECTED`, the money is returned               |
| `400`     | HTTP 400                                        | `REJECTED`, the money is returned               |
| `503`     | HTTP 503, then `APPROVED`                       | `PENDING`, about 40 seconds later `COMPLETED`   |
| `504`     | Answer after 15 seconds, then `APPROVED`        | `PENDING`, about 40 seconds later `COMPLETED`   |
| any other | `APPROVED`                                      | `COMPLETED`                                     |

For `503` and `504` the stub alternates between the two answers. It does not track references, so send these
amounts one at a time.

### Configuration

| Variable                  | Default                                          | Meaning                                                  |
|---------------------------|--------------------------------------------------|----------------------------------------------------------|
| `DB_URL`                  | `jdbc:postgresql://localhost:5432/money_transfer` | Database address                                        |
| `DB_USERNAME`             | `money_transfer`                                 | Database user                                            |
| `DB_PASSWORD`             | none, required                                   | Database password                                        |
| `JWT_SECRET`              | none, required                                   | Key that signs access tokens, at least 32 bytes          |
| `VENDOR_BASE_URL`         | `http://localhost:8081`                          | Vendor address                                           |
| `SPRING_FLYWAY_LOCATIONS` | `classpath:db/migration`                         | Add `,classpath:db/testdata` to load the test data       |

Timeouts are in [application.yml](src/main/resources/application.yml). The secrets in `docker-compose.yml` are
for local use only. Set `DB_PASSWORD` and `JWT_SECRET` in the environment or in a `.env` file to replace them.

## Tests

JDK 21 and a running Docker are needed:

```bash
./mvnw verify
```

- Unit tests cover the business logic.
- Integration tests call the API with a real PostgreSQL (Testcontainers) and the vendor as an HTTP stub
  (WireMock). They also check parallel requests: two transfers that compete for the same money, the same request
  sent several times at once, and two users who pay each other.

## API

| Method and path                 | Token | Description                                        |
|---------------------------------|-------|----------------------------------------------------|
| `POST /api/users`               | no    | Create a user                                      |
| `POST /api/auth/login`          | no    | Get an access token                                |
| `GET /api/users/{id}`           | yes   | User and balance                                   |
| `POST /api/transfers`           | yes   | Send money                                         |
| `GET /api/transfers/{reference}`| yes   | Transfer and its status                            |
| `GET /api/users/{id}/history`   | yes   | Transfers for a period of dates, in pages          |

Users can read only their own data. The sender is always the owner of the token, so nobody can send another
user's money. `POST /api/auth/login` is not in the assignment, it was added for JWT.

### Create a user

```bash
curl -X POST http://localhost:8090/api/users \
  -H 'Content-Type: application/json' \
  -d '{"username": "olim", "password": "a-long-password"}'
```

`201 Created`

```json
{"id": 4, "username": "olim", "balance": 0.00}
```

### Log in

```bash
curl -X POST http://localhost:8090/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username": "ali", "password": "password123"}'
```

```json
{"accessToken": "eyJ...", "tokenType": "Bearer", "expiresInSeconds": 3600}
```

The next examples use this token:

```bash
TOKEN=eyJ...
```

### Get a user and the balance

```bash
curl http://localhost:8090/api/users/1 -H "Authorization: Bearer $TOKEN"
```

```json
{"id": 1, "username": "ali", "balance": 1000000.00}
```

### Send money

```bash
curl -X POST http://localhost:8090/api/transfers \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: 5f0c7a52-1d3b-4a55-9a43-0a4f6f0f7c11' \
  -H 'Content-Type: application/json' \
  -d '{"receiverId": 2, "amount": 150000.00}'
```

`201 Created`

```json
{
  "reference": "0dfb7e53-e48a-4225-8c02-13bb2aedc3e9",
  "senderId": 1,
  "receiverId": 2,
  "amount": 150000.00,
  "status": "COMPLETED",
  "createdAt": "2026-12-26T11:13:59.021014Z",
  "finishedAt": "2026-12-26T11:13:59.184305Z"
}
```

`finishedAt` is the time when the vendor decision was applied, `null` while the transfer is `PENDING`.

`Idempotency-Key` is required. The client creates a new key for each transfer and sends the same key when it
repeats a request, for example after a lost connection. A repeat never takes the money twice.

| Status | Meaning                                                                              |
|--------|--------------------------------------------------------------------------------------|
| `201`  | The vendor has decided, the transfer is `COMPLETED` or `REJECTED`                    |
| `202`  | No clear answer from the vendor yet, the transfer is `PENDING` and will be finished later |
| `200`  | The key was already used for this transfer, the response is the first transfer       |
| `400`  | Invalid request, or a transfer to yourself                                           |
| `404`  | The receiver does not exist                                                          |
| `409`  | The key was already used for another receiver or amount                              |
| `422`  | Not enough money                                                                     |

### Get a transfer

```bash
curl http://localhost:8090/api/transfers/0dfb7e53-e48a-4225-8c02-13bb2aedc3e9 \
  -H "Authorization: Bearer $TOKEN"
```

The response is the same as above. The sender sees the transfer in every status, the receiver only when it is
`COMPLETED`.

### Get the history

```bash
curl "http://localhost:8090/api/users/1/history?from=2026-12-01&to=2026-12-31&page=0&size=20" \
  -H "Authorization: Bearer $TOKEN"
```

One transfer is shown here:

```json
{
  "items": [
    {
      "reference": "0b0f6a52-6c0e-4c0e-9d7e-3f1f5a1c0004",
      "direction": "INCOMING",
      "counterpartyId": 3,
      "amount": 10000.00,
      "status": "COMPLETED",
      "createdAt": "2026-12-15T18:45:00Z",
      "finishedAt": "2026-12-15T18:45:01Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalItems": 1,
  "totalPages": 1
}
```

`from` and `to` are required and both days are included. Days start at midnight in Tashkent (`history.time-zone`),
`createdAt` is in UTC. `page` starts at 0, `size` is 20 by default and at most 100. The newest transfers come first.

### Errors

All errors have the same format ([RFC 9457](https://www.rfc-editor.org/rfc/rfc9457)) with a `code` for programs.
`errors` is present only when the validation fails:

```json
{
  "status": 400,
  "title": "Bad Request",
  "detail": "Request validation failed",
  "code": "VALIDATION_FAILED",
  "errors": [{"field": "amount", "message": "must be greater than 0"}]
}
```

A missing or invalid token gives `401`, another user's data gives `403`.

## Database

The schema is created by [Flyway migrations](src/main/resources/db/migration).

**`users`**

| Column          | Type            | Notes                                  |
|-----------------|-----------------|----------------------------------------|
| `id`            | `BIGINT`        | Primary key, identity                  |
| `username`      | `VARCHAR(50)`   | Unique                                 |
| `password_hash` | `VARCHAR(100)`  | BCrypt                                 |
| `balance`       | `NUMERIC(19,2)` | `CHECK (balance >= 0)`                 |

**`transfers`**

| Column            | Type            | Notes                                                         |
|-------------------|-----------------|---------------------------------------------------------------|
| `reference`       | `UUID`          | Primary key, the same `reference` is sent to the vendor       |
| `sender_id`       | `BIGINT`        | References `users`                                            |
| `receiver_id`     | `BIGINT`        | References `users`, must differ from `sender_id`              |
| `amount`          | `NUMERIC(19,2)` | `CHECK (amount > 0)`                                          |
| `status`          | `VARCHAR(20)`   | `PENDING`, `COMPLETED` or `REJECTED`                          |
| `created_at`      | `TIMESTAMPTZ`   |                                                               |
| `idempotency_key` | `VARCHAR(64)`   | Unique together with `sender_id`                              |
| `next_attempt_at` | `TIMESTAMPTZ`   | When to ask the vendor again, used only while `PENDING`       |
| `attempts`        | `INT`           | How many times the vendor was asked again                     |
| `finished_at`     | `TIMESTAMPTZ`   | When the vendor decision was applied, empty while `PENDING`   |

Indexes: `(sender_id, created_at)` and `(receiver_id, created_at)` for the history, and `(next_attempt_at)` only
for `PENDING` rows for the retry job.

## How a transfer works

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Service
    participant D as PostgreSQL
    participant V as Vendor
    C->>S: POST /api/transfers
    rect rgba(128, 128, 128, 0.15)
        S->>D: Transaction 1: save the transfer as PENDING, take the money from the sender
    end
    S->>V: POST /api/v1/payments (no open transaction)
    alt APPROVED
        V-->>S: APPROVED
        S->>D: Transaction 2: COMPLETED, give the money to the receiver
        S-->>C: 201 COMPLETED
    else DECLINED or HTTP 400
        V-->>S: DECLINED
        S->>D: Transaction 2: REJECTED, return the money to the sender
        S-->>C: 201 REJECTED
    else timeout, HTTP 500 or 503
        S-->>C: 202 PENDING
        Note over S,V: The retry job asks again with the same reference
    end
```

1. **The money is reserved first.** The first transaction saves the transfer and reduces the sender's balance with
   one statement: `UPDATE users SET balance = balance - :amount WHERE id = :id AND balance >= :amount`. If there is
   not enough money, nothing is saved and the vendor is not called. Two parallel transfers cannot spend the same money.
2. **The vendor is called outside of a transaction.** It may answer in up to 10 seconds, and an open transaction
   would hold a database connection and a row lock all this time.
3. **The second transaction applies the decision.** It changes the status only if the transfer is still `PENDING`,
   so the money moves once even when a request and the retry job finish the same transfer together.

### When the vendor does not answer

After a timeout the vendor may have approved the payment, so returning the money would be a mistake. The transfer
stays `PENDING` and the money stays reserved until the vendor gives a clear answer.

A job runs every 10 seconds and asks the vendor again about such transfers. The vendor returns the first result for
a repeated `reference`, so asking again is safe. The first retry comes after 30 seconds, then the delay doubles up to
1 hour. A transfer that is still `PENDING` after 10 retries is written to the log as a warning.

The job also finishes transfers that were interrupted by a crash of the application. Several instances of the
application can work together: `FOR UPDATE SKIP LOCKED` gives each transfer to only one of them.

HTTP 400 means that the request itself is wrong and will not be accepted later. The transfer becomes `REJECTED`, the
money is returned, and the case is written to the log as an error.

## Possible next steps

- Publish status changes to Kafka through an outbox table, for example to notify users.
- Add refresh tokens, now a user logs in again after 1 hour.
- Move the balance to a separate `accounts` table if a user needs several accounts.
