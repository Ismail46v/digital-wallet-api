# Digital Wallet API

Spring Boot 3.4 backend for a digital wallet: users, multi-currency wallets, atomic transfers with idempotency,
tags and filtered transaction history. Team: **Ismail** and **Erdzhan**.

| | |
|---|---|
| Java | 21 |
| Spring Boot | 3.4.13 (Maven Wrapper, Maven 3.9.11) |
| Database | PostgreSQL 16, Flyway migrations, `ddl-auto: validate` |
| Mapping | MapStruct 1.6.3 + Lombok |
| API docs | springdoc-openapi 2.8.8 |
| Tests | JUnit 5, Mockito, Testcontainers 1.21.4 (real PostgreSQL, no H2) |

## Getting started

Prerequisites: **JDK 21** and **Docker** (Docker Desktop on Windows/macOS). Maven is not needed; use the wrapper.

```bash
# 1. Start PostgreSQL 16 (database wallet_db, user/password wallet/wallet)
docker compose up -d

# 2. Run the application
./mvnw spring-boot:run          # Windows: mvnw.cmd spring-boot:run

# 3. Open Swagger UI
#    http://localhost:8080/swagger-ui.html   (OpenAPI JSON: http://localhost:8080/v3/api-docs)
```

### Database port
The compose file publishes PostgreSQL on host port **5433** by default, because 5432 is often taken by a
locally installed PostgreSQL. The application uses the same default. To use another port, set `DB_PORT` for
**both** commands:

```bash
DB_PORT=5432 docker compose up -d
DB_PORT=5432 ./mvnw spring-boot:run
```

Other connection settings: `DB_HOST` (localhost), `DB_NAME` (wallet_db), `DB_USER` (wallet), `DB_PASSWORD` (wallet).

### Tests
```bash
./mvnw test
```
Docker must be running. Integration tests start their own throw-away PostgreSQL 16 container through Testcontainers
(random port, independent of `docker compose`).

## Project layout (`com.wallet`)

| Package | Contents |
|---|---|
| `config` | OpenAPI configuration |
| `entity` | `User`, `Wallet`, `Category`, `Transaction`, `Tag`, the enums, and `BaseEntity` (id + proxy-safe `equals`/`hashCode`) |
| `repository` | One Spring Data repository per entity |
| `dto.request` / `dto.response` | API contracts (`TransactionResponse`, `TagResponse`, `PageResponse`, ...) |
| `mapper` | MapStruct mappers (`componentModel = "spring"`) |
| `service` | Business logic. Transactions live here (`open-in-view` is off) |
| `controller` | REST controllers under `/api/v1` |
| `exception` | `ApiException` hierarchy, `ErrorResponse`, `GlobalExceptionHandler` |

Database schema: `src/main/resources/db/migration/V1__init_schema.sql`.

## Conventions (both developers)

- Money is always `BigDecimal` with scale 4 (`NUMERIC(19,4)`). Compare with `compareTo`, never with `equals`.
- Entities use `@Getter`/`@Setter`/`@NoArgsConstructor` only. Never `@Data` or `@ToString`. Associations are `LAZY`.
- Every balance change locks the wallet row with `WalletRepository.findByIdForUpdate(id)` inside a `@Transactional`
  service method. When locking two wallets, lock the **smaller id first**.
- Business errors extend `ApiException` and carry their HTTP status. `GlobalExceptionHandler` turns them into
  `ErrorResponse` automatically.
- Mapping to DTOs happens inside the service transaction. Fetch-join associations needed for lists, so there is no N+1.
- Schema changes go in a **new** Flyway file (`V2__...sql`, ...). Never edit `V1` once it is pushed. Agree on the
  version number with your teammate first, so two branches do not both add `V2`.

## API: Ismail's module (implemented)

| Method & path | Result |
|---|---|
| `POST /api/v1/tags` | 201 + `Location`. Name is `trim().toLowerCase()`, unique (409), `@NotBlank @Size(max=50)` (400) |
| `GET /api/v1/tags` | 200, all tags sorted by name |
| `GET /api/v1/tags/{id}` | 200 / 404 |
| `PUT /api/v1/tags/{id}` | 200 / 404 / 409 |
| `DELETE /api/v1/tags/{id}` | 204 / 404. Links in `transaction_tags` are removed by `ON DELETE CASCADE` |
| `POST /api/v1/transactions/{transactionId}/tags/{tagId}` | 200 + updated `TransactionResponse` (idempotent) / 404 |
| `DELETE /api/v1/transactions/{transactionId}/tags/{tagId}` | 200 + updated `TransactionResponse` (idempotent) / 404 |
| `POST /api/v1/transfers` (header `Idempotency-Key`) | 201 / 400 / 404 / 409 / 422, see below |
| `GET /api/v1/wallets/{walletId}/transactions` | 200 paginated history / 400 / 404, see below |

### Transfers (`TransferService`)
Everything runs in one `@Transactional` method:
1. Self-transfer or invalid amount → 400, before any database access.
2. `Idempotency-Key` already used → 409.
3. Both wallet rows are locked with `findByIdForUpdate` in ascending id order (deadlock prevention).
4. Validation on the locked rows: both `ACTIVE` (409), same currency (400), enough funds (422).
5. Category and tags must exist (404).
6. Balances are moved and the `Transaction` is stored with `saveAndFlush`.

If two concurrent requests use the same key, the `UNIQUE` violation on `uq_transactions_idempotency_key` is
translated into `DuplicateIdempotencyKeyException`, so the client gets 409 and never 500.

Example:
```bash
curl -X POST http://localhost:8080/api/v1/transfers \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: 5f0c...-uuid' \
  -d '{"fromWalletId":1,"toWalletId":2,"amount":120.50,"tagIds":[1],"description":"rent"}'
```

### Transaction history
`GET /api/v1/wallets/{walletId}/transactions?fromDate=2026-01-01T00:00:00Z&toDate=2026-12-31T23:59:59Z&type=TRANSFER&categoryId=3&tagIds=1,2&page=0&size=20&sort=createdAt,desc`

- All filters are optional. Dates are ISO-8601 instants and the range is inclusive. `tagIds` matches **any** of the tags.
- Sortable by `createdAt` (default, desc), `amount`, `id`, `type`, `status`. Ties are broken by `id desc`.
- Two-step fetch: query 1 pages over ids in the database. Query 2 loads those rows with
  `LEFT JOIN FETCH` of tags, category and wallets. The SQL count per request is constant (no N+1), and in-memory
  pagination (HHH90003004) is configured as a hard error.

### Tests
| Test | What it proves |
|---|---|
| `TransferServiceTest` (Mockito) | Every business rule; lock order via `InOrder`; idempotency race translation |
| `TagServiceTest` (Mockito) | CRUD, normalization, duplicates |
| `TransferConcurrencyIntegrationTest` | 20 opposing transfers: no deadlock, money conserved. 5× double-spend: exactly 3 succeed. 5× same key: exactly 1 succeeds |
| `TransactionHistoryIntegrationTest` | Every filter, pagination, sorting, 400/404, and a constant SQL count |
| `TagApiIntegrationTest`, `TransferApiIntegrationTest` | HTTP status codes 201/200/204/400/404/409/422 and the error body |
| `ApplicationSmokeIntegrationTest` | Flyway, schema validation, effective config, OpenAPI |

## API: Erdzhan's module (implemented)

| Method & path | Result |
|---|---|
| `POST /api/v1/users` | 201 + `Location`. Email normalized (`trim().toLowerCase(Locale.ROOT)`), unique (409) / 400 / 409 |
| `GET /api/v1/users` | 200 paginated `PageResponse<UserResponse>` (default `createdAt,desc`) |
| `GET /api/v1/users/{id}` | 200 / 404 |
| `PUT /api/v1/users/{id}` | 200 / 400 / 404 / 409 |
| `DELETE /api/v1/users/{id}` | 204 / 404 / 409 (`UserHasWalletsException` if user owns wallets) |
| `POST /api/v1/categories` | 201 + `Location`. Name trimmed, case-insensitive uniqueness check (409) / 400 / 409 |
| `GET /api/v1/categories` | 200 list sorted by name, optional `?type=INCOME\|EXPENSE\|TRANSFER` |
| `GET /api/v1/categories/{id}` | 200 / 404 |
| `PUT /api/v1/categories/{id}` | 200 / 400 / 404 / 409 |
| `DELETE /api/v1/categories/{id}` | 204 / 404 / 409 (`CategoryInUseException` if referenced by transactions) |
| `POST /api/v1/wallets` | 201 + `Location`. Creates `ACTIVE` wallet with `0.0000` balance / 400 / 404 |
| `GET /api/v1/wallets/{id}` | 200 / 404 |
| `GET /api/v1/users/{userId}/wallets` | 200 list of user's wallets / 404 |
| `PATCH /api/v1/wallets/{id}/status` | 200 / 400 / 404 / 409 (`CLOSED` cannot reopen; closing requires zero balance) |
| `POST /api/v1/wallets/{walletId}/deposit` (header `Idempotency-Key`) | 201 / 400 / 404 / 409 (`sourceWallet = null`, `targetWallet = wallet`) |
| `POST /api/v1/wallets/{walletId}/withdraw` (header `Idempotency-Key`) | 201 / 400 / 404 / 409 / 422 (`sourceWallet = wallet`, `targetWallet = null`) |
| `GET /api/v1/users/{userId}/reports/monthly?year=2026&month=11` | 200 `MonthlyReportResponse` aggregated by currency, type and category / 400 / 404 |

### Deposits, withdrawals and monthly report
Everything runs in `@Transactional` service methods (`WalletOperationService`, `ReportService`):
1. `Idempotency-Key` check before locking; concurrent duplicates are mapped to `DuplicateIdempotencyKeyException` (409).
2. Wallet row is locked with `findByIdForUpdate(walletId)` before reading balance or status.
3. Status check (`ACTIVE` required -> 409) and balance check on withdrawals (422); `DEPOSIT` sets `sourceWallet = null`, `WITHDRAWAL` sets `targetWallet = null`.
4. Optional `categoryId` and `tagIds` are validated (404 when missing).
5. Monthly report computes UTC `[from, to)` via `YearMonth.of(year, month)` and aggregates `COMPLETED` transactions with a JPQL DTO projection grouped by category, type and currency.

### Tests
| Test | What it proves |
|---|---|
| `UserServiceTest` (Mockito) | CRUD, email normalization, duplicate email (409), delete user with wallets (409) |
| `CategoryServiceTest` (Mockito) | CRUD, type filter, duplicate name (409), delete category in use (409) |
| `WalletServiceTest` (Mockito) | Wallet creation, status transitions, non-zero balance close guard (409), reopening `CLOSED` (409) |
| `WalletOperationServiceTest` (Mockito) | Deposit/withdrawal happy paths, `FROZEN` guard (409), insufficient funds (422), idempotency & missing relations (404) |
| `WalletConcurrencyIntegrationTest` | 5× concurrent withdrawals (double-spend guard), 5× same idempotency key, concurrent close vs. deposit |
| `UserApiIntegrationTest`, `CategoryApiIntegrationTest`, `WalletApiIntegrationTest` | HTTP status codes 201/200/204/400/404/409/422, `Location` headers, idempotency and error bodies |
| `MonthlyReportIntegrationTest` | UTC month filtering, currency separation, transaction types, category grouping and 400/404 responses |
````[cite: 22]

Копираш го с бутона **Copy**, поставяш го в `README.md`, запазваш и го качваш.
