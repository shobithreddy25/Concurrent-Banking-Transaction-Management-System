# BankSync

A small banking simulator for practicing Java transactions. All amounts are virtual Indian rupees. No real financial services are connected.

## Run locally

Install Docker Desktop with Compose. From the project root, create a private `.env` by copying `.env.example` and filling all four values. Use a different random string of at least 32 characters for each.

On Windows, PowerShell can generate the file for you once.

```powershell
if (!(Test-Path .env)) {
  Get-Content .env.example | Where-Object { $_ -match '=$' } | ForEach-Object { $_ + [guid]::NewGuid().ToString('N') } | Set-Content -Encoding ascii .env
}
docker compose up --build
```

Open [BankSync](http://localhost:5173) when [health](http://localhost:8080/actuator/health) returns UP. The first run creates demo users. Use the value of `DEMO_PASSWORD` from your local file for each.

| Sign in | Try this |
| --- | --- |
| maya@example.test | Deposit funds, transfer between the two active accounts and download a CSV statement. |
| ravi@example.test | View an incoming transfer or request a new account. |
| admin@example.test | Approve an account, freeze it, review alerts or run a concurrency test. |

New customers can register and request an account. Sign in as the administrator to approve it. Use `docker compose down` to stop the app. The database volume retains users and passwords between runs.

## How a transfer works

React and TypeScript use Axios to call Spring Boot. Tailwind styles the dashboard and Recharts displays recent spending. Spring Security verifies JWTs and enforces customer and admin roles. Flyway creates the MySQL schema.

1. The client sends a unique `Idempotency-Key` with the payment. Retrying the same request returns the stored result.
2. Spring locks both accounts in account-number order. The service checks ownership, account state, funds and the daily outgoing limit.
3. JPA updates the balances using BigDecimal. The same MySQL transaction records a debit and credit. Any unexpected exception rolls back both sides. Declined payments keep a failure record without moving funds.

See [Swagger UI](http://localhost:8080/swagger-ui/index.html) for endpoints. Start with `POST /api/auth/login`, then authorize with the returned access token. The main endpoints are `/api/accounts`, `/api/transactions`, `/api/statement` and `/api/admin/accounts`.

## Development

Use JDK 21, Maven 3.9, Node 22.14+ and MySQL 8. Create a database called `banksync` and a user with privileges on that database. Export `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `DEMO_ENABLED=true` and `DEMO_PASSWORD` in your shell. Maven does not load the Compose environment file. The default database is localhost:3306.

- In `backend`, run `mvn spring-boot:run`.
- In `frontend`, run `npm ci`, then `npm run dev`.
- Run `mvn test` in `backend` with Docker available for Testcontainers. Alternatively set `TEST_DB_URL` (JDBC), `TEST_DB_USER` and `TEST_DB_PASSWORD` for a dedicated disposable MySQL database. Tests write to that database. Coverage is in `target/site/jacoco/index.html`.
- Run `npm run build` in `frontend` for type checking and a production build.

## Verification and limits

Nine integration tests passed locally against MySQL 8.0.41 with JDK 23 compiling for Java 21. They cover authorization, transfers, reversals, rollback during a write, duplicate requests, concurrent withdrawals and ledger consistency. The React production build passed. Both demo roles and OpenAPI were checked over HTTP. Docker Compose and browser interactions were not verified locally.

This is a teaching project. Demo users share a development password, tokens are held in memory, rate limits are per server and alerts use simple rules. Performance tests measure service calls between isolated accounts, excluding network time. Choose 10 to 1,000 requests to see results for your machine. Keep the application on localhost.
