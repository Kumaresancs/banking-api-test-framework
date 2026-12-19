---
applyTo: "src/test/java/**/*.java"
description: "Rules for REST Assured + TestNG API tests in this repo"
---

When writing or editing a test class:

- Start from the closest existing class in `com.neobank.tests.api` and match its style.
- One behaviour per test method; the method name reads as the expected behaviour.
- Prefer `@DataProvider` tables for input variations (label, input, expected status, expected code).
- For concurrency tests, start all threads behind a `CountDownLatch` and assert on final state
  (balances, counts), never on timing.
- After adding tests, run `mvn test -Dgroups=<group>` and check `target/api-coverage.md`.
