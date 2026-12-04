# QA: backoffice

- Strategy: unit-test the pure pricing engine; run end-to-end API tests on a real server with an in-memory DB; screenshot the backoffice in headless Chrome; type-check Android against stubs; leave the real device run to the manual script.
- Result: 22/22 server tests passing. UI defects found in screenshots were fixed. Android type-check is clean.
- Report: `reviews/2026-12-04-qa-report.md`
- Quality gate: CI must pass the server tests and build the APK before a demo.
