# How GitHub Copilot is used in this repo

Copilot is set up as a team tool, not a personal autocomplete. The rules live in the repo,
so every engineer (and every Copilot session) writes tests the same way.

## What is configured

| File | What it does |
|---|---|
| `.github/copilot-instructions.md` | Repo-wide rules: architecture, banking rules (money as decimal strings, idempotency keys, problem+json), what every test must assert, what is never allowed |
| `.github/instructions/api-tests.instructions.md` | Extra rules applied automatically to files under `src/test/java` |
| `.github/prompts/generate-api-tests.prompt.md` | `/generate-api-tests`: reads the OpenAPI contract and existing tests, proposes a test-case table (positive, negative, boundary, BOLA, schema), waits for approval, then writes the class |
| `.github/prompts/review-api-tests.prompt.md` | `/review-api-tests`: reviews a test class against a 10-point bank QA checklist |
| `.github/prompts/close-coverage-gaps.prompt.md` | `/close-coverage-gaps`: reads `target/api-coverage.md` and writes tests for documented responses nobody exercised |

Prompt files run in VS Code, Visual Studio and JetBrains Copilot Chat: type `/` and the file name.

## The workflow

1. **Contract first.** A new endpoint lands in `openapi/neobank-payments.yaml`.
2. **Design with Copilot, decide as a human.** `/generate-api-tests` proposes the test-case table.
   The engineer adds the cases only a domain expert would think of (for example, paying from
   another customer's account, or ten retries arriving at once) and approves it.
3. **Generate, then review.** Copilot writes the class following the repo rules; `/review-api-tests`
   checks it against the checklist before the pull request.
4. **Measure.** `mvn test` writes `target/api-coverage.md`: every documented status code per operation,
   covered or not. `/close-coverage-gaps` turns the gaps into tests.
5. **Prove the tests work.** CI injects real defects into the API (`-Dneobank.bug=...`) and requires the
   suite to fail for each one. AI-generated tests that pass against a broken API are rejected.

## Guardrails

- The checklist and the defect-injection job are the quality bar, whoever (or whatever) wrote the test.
- Copilot never weakens an assertion to make a test pass; a red test against a wrong API is the right outcome.
- Only synthetic test data. No real customer data goes into prompts or the repo.
