---
agent: 'agent'
description: 'Generate REST Assured tests for one API operation from the OpenAPI contract'
---

You are a senior SDET at a bank. Generate TestNG + REST Assured tests for this operation:

**Operation:** ${input:operation:e.g. POST /v1/payments}

Steps:
1. Read [the contract](../../openapi/neobank-payments.yaml) for the operation: parameters, request
   schema, every documented response code, and the rules in its description.
2. Read [the API client](../../src/test/java/com/neobank/tests/core/ApiClient.java),
   [the test base](../../src/test/java/com/neobank/tests/core/ApiTestBase.java) and one existing test
   class in `src/test/java/com/neobank/tests/api/` to match the style.
3. Before writing code, list the test cases in a table: ID, type (positive, negative, boundary,
   security, contract), input, expected status and `code`. Cover:
   - every documented response code at least once
   - each validation rule with a value just inside and just outside the limit
   - BOLA: the same call made with another customer's token
   - missing and forged token
   - schema validation of every response body
   - for money-moving calls: balances before and after, and no movement on rejection
4. Wait for my confirmation of the table, then write the test class following
   `.github/copilot-instructions.md`.
5. Tell me which cases you could NOT automate and why.
