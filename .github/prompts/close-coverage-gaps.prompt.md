---
agent: 'agent'
description: 'Write tests for documented API responses that the suite never exercised'
---

1. Run `mvn -q test` and open [the API coverage report](../../target/api-coverage.md).
2. For every row marked **no**, explain in one line what request would produce that status.
   If the status cannot be produced through the public API (for example a 500), say so and skip it.
3. Add the missing tests to the matching class in `src/test/java/com/neobank/tests/api/`,
   following `.github/copilot-instructions.md`.
4. Run `mvn -q test` again and show the coverage before and after.
