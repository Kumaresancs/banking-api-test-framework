---
agent: 'ask'
description: 'Review an API test class against the bank QA checklist'
---

Review ${file} as a strict test architect. For each item answer PASS or FAIL with the line number:

1. Every test has an ID and a one-sentence requirement in `description`.
2. Every response is checked on status AND body (code, key fields); success and error bodies use schema validation.
3. Money is compared as BigDecimal / decimal strings, never doubles.
4. Rejections also prove no money moved.
5. Boundaries are tested at, below and just above each limit.
6. Security: BOLA, missing token and forged token are covered for the endpoints used.
7. No `Thread.sleep`, no hard-coded tokens or secrets, no real personal data.
8. Tests are independent (no order dependence, no shared mutable state).
9. Names and descriptions say the expected behaviour, not the steps.
10. Anything likely to be flaky (timing, ordering, shared data).

Then list the three most valuable missing test cases, with ID, input and expected result.
Do not rewrite the file unless I ask.
