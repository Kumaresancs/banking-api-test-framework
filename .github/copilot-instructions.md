# Copilot instructions: NeoBank API test framework

This repo tests the NeoBank Payments API (contract: `openapi/neobank-payments.yaml`) with
Java 17, REST Assured 5, TestNG 7 and AssertJ. Follow these rules in every suggestion.

## Architecture
- Tests live in `src/test/java/com/neobank/tests/api` and extend `ApiTestBase` (fresh, seeded API per test).
- Call the API only through `ApiClient` methods. Never build URLs, headers or tokens in a test.
- Build request bodies with `Payments.of(...)`. Use `TestUsers` constants for users and accounts.
- If a new endpoint is needed, add one typed method to `ApiClient` first.

## Banking rules that tests must respect
- Money is a decimal string with 2 places ("1500.50"). Compare with `isEqualByComparingTo`, never doubles.
- Every payment call needs an `Idempotency-Key` (use `Payments.newKey()`) unless the test is about the missing key.
- Errors are RFC 7807 `application/problem+json`; assert both the HTTP status and the `code`.

## What every test must have
- `@Test(groups = {...}, description = "<ID> <requirement in one sentence>")`, e.g. `"PAY-04 ..."`.
  Groups: smoke, regression, negative, boundary, security, contract, concurrency, resilience.
- Assertions on status AND body. Add `matchesJsonSchemaInClasspath("schemas/<name>.json")` for every success
  and error body.
- For rejections, also assert that no money moved (check the balance after).
- Boundary tests use a `@DataProvider` with the values below, at and just above the limit.
- Security tests cover OWASP API Top 10 risks: BOLA (another customer's ids), missing or forged token,
  data exposure (masked numbers only), and no internal details in errors.

## Never
- `Thread.sleep` for waiting, hard-coded tokens, real customer data, printing secrets,
  or assertions that only check the status code.
- Weakening an existing assertion to make a test pass. If the API looks wrong, write the failing test
  and say so.
