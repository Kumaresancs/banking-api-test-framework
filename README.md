# Banking API Test Framework

**Java + REST Assured + TestNG framework for a payments API: functional, boundary, security (OWASP API Top 10), idempotency, concurrency and contract tests, with an API coverage report, fault injection that proves the tests catch real defects, and GitHub Copilot set up as a team tool.**

![CI](https://github.com/Kumaresancs/banking-api-test-framework/actions/workflows/api-tests.yml/badge.svg)

> Status: the API under test and its 6 fault modes are verified; the full Maven build is being verified in CI on the first run.

Most API test suites check that the happy path returns 200. Payments fail in other places:
a retry that debits twice, two requests that overdraw an account together, a limit that is off by one paisa,
a customer who can read someone else's account by changing an id. This framework is built around those risks.

## What it tests

| Area | What is checked | Example |
|---|---|---|
| Functional | Payments debit and credit the exact amount; balances, payment lookup, paginated ledger with running balance | PAY-01, TXN-01 |
| Money precision | Amounts are decimal strings, compared as BigDecimal; 10 x ₹0.10 is exactly ₹1.00 | PAY-02 |
| Negative | 11 invalid payments (zero, negative, 3 decimals, wrong type, USD, same account, unknown beneficiary, long reference, someone else's source account) each get the precise error **and no money moves** | PAY-03 |
| Boundary | Per-payment limit at ₹199,999.99 / ₹200,000.00 / ₹200,000.01; daily limit ₹5,00,000; full balance vs one paisa more | PAY-04 to PAY-06 |
| Security (OWASP API Top 10) | BOLA on accounts, balances, transactions and payments; missing and forged tokens on every endpoint; no user or account enumeration; masked account numbers; no internals in errors | AUTH-02 to 04, ACC-04/05, PAY-07, ERR-01 |
| Idempotency | Replays return the original payment and debit once; same key with a different body is 409; missing key is 400; 10 simultaneous retries still debit once; keys scoped per customer | IDEM-01 to 05 |
| Concurrency | 20 parallel ₹10,000 payments from ₹1,00,000: exactly 10 succeed and the balance ends at ₹0.00; total money in the bank is conserved under parallel load | CONC-01, CONC-02 |
| Contract | JSON Schema validation of every success and error body (RFC 7807 problem+json), trace id on every error, `Cache-Control: no-store` on balances | all classes |
| Performance budget | Every call must answer within 2 seconds | `ApiClient.SLA_MS` |

28 test methods, 55 test executions with data providers. Every test carries a requirement ID and TestNG groups
(`smoke`, `regression`, `negative`, `boundary`, `security`, `contract`, `concurrency`, `resilience`).

## Proving the tests work: fault injection

The API under test can be started with real defects switched on. CI runs the suite against each one and
**fails the build if the suite stays green**. This is mutation testing for an API test suite, and it is how
AI-generated tests are held to account too.

| `-Dneobank.bug=` | Injected defect | Caught by |
|---|---|---|
| `bola` | Any customer can read any account or payment, and pay from it | ACC-04, PAY-03, PAY-07 |
| `idempotency` | Retries are booked again (double debit) | IDEM-01, IDEM-02, IDEM-04 |
| `limit` | Off-by-one: ₹200,000.01 is accepted | PAY-04 |
| `race` | Check-then-act without a lock: parallel payments overdraw | CONC-01, IDEM-04 |
| `schema` | Amounts returned as JSON numbers instead of strings | Schema checks in ACC-03, PAY-01, TXN-01 |
| `leak` | Error responses expose exception details | ERR-01 |

## API coverage report

A REST Assured filter records every method, path and status the suite exercised. After the run,
`target/api-coverage.md` lists every operation and documented response code in
[`openapi/neobank-payments.yaml`](openapi/neobank-payments.yaml) as covered or not. The uncovered rows are the
test backlog, and the input to the Copilot prompt that closes them.

## GitHub Copilot as a team tool

| File | Purpose |
|---|---|
| [`.github/copilot-instructions.md`](.github/copilot-instructions.md) | Repo rules Copilot follows: architecture, banking rules, what every test must assert, what is never allowed |
| [`.github/instructions/api-tests.instructions.md`](.github/instructions/api-tests.instructions.md) | Extra rules applied to every file under `src/test/java` |
| [`/generate-api-tests`](.github/prompts/generate-api-tests.prompt.md) | Reads the OpenAPI contract, proposes a test-case table (positive, negative, boundary, BOLA, schema), waits for approval, then writes the class |
| [`/review-api-tests`](.github/prompts/review-api-tests.prompt.md) | Reviews a test class against a 10-point bank QA checklist |
| [`/close-coverage-gaps`](.github/prompts/close-coverage-gaps.prompt.md) | Turns uncovered rows in the coverage report into tests |

The workflow, and the guardrails that keep AI-written tests honest, are in [docs/ghcp-workflow.md](docs/ghcp-workflow.md).

## Quick start

```bash
mvn test                                   # full suite against an in-process API (Java 17+)
mvn test -Dgroups=smoke                    # one group: smoke, security, boundary, concurrency...
mvn test -Dneobank.bug=race                # inject a defect: the suite must go red
mvn test -Dbase.url=https://sit.example    # same suite against a deployed environment seeded with the test data
cat target/api-coverage.md
```

Explore the API by hand (Postman, curl): `mvn compile exec:java` starts it on http://localhost:8080.
Add `-Dneobank.bug=bola` to explore a defect. Users: priya / Passw0rd!, arjun / Arjun@123, meera / Meera@123 (synthetic).

## Project layout

```
openapi/neobank-payments.yaml       API contract (source of truth for coverage)
src/main/java/com/neobank/api/      NeoBank Payments API under test (JDK HTTP server, in-memory bank, fault injection)
src/test/java/.../core/             ApiClient (one method per operation, SLA, secret masking), ApiTestBase, test data
src/test/java/.../coverage/         coverage filter + reporter (TestNG listener)
src/test/java/.../api/              Auth, Accounts, Payments, Idempotency, Concurrency, ErrorHandling tests
src/test/resources/schemas/         JSON Schemas for every response, including problem+json
.github/                            Copilot instructions and prompt files, CI workflow
docs/ghcp-workflow.md               How Copilot is used, and its guardrails
```

## Design decisions

- **Fresh API per test.** Every test starts its own seeded API on a free port, so tests never depend on order or each other.
- **One client, typed methods.** Tests never build URLs or headers; a contract change is fixed in one place.
- **Money as strings and BigDecimal.** Doubles lose paise. The contract forbids JSON numbers for money, and the schemas enforce it.
- **404, not 403, for other customers' resources.** Attackers can't learn which ids exist; tests check unknown and foreign ids look identical.
- **Secrets never in logs.** REST Assured logs requests only on failure and masks `Authorization` and `Idempotency-Key`.
- **Tests are tested.** Six injected defects, each of which must turn the build red.

## Roadmap

- Pact consumer-driven contract tests for the mobile app
- k6 or Gatling load profile on the payment endpoint
- Allure report with requirement links
- Generate the first draft of new test classes from the OpenAPI diff of each pull request

Built by [Kumaresan Ganesan](https://www.linkedin.com/in/kumaresan-ganesh/), SDET / Test Architect.
