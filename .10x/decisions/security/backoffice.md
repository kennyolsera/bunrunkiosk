# Security: backoffice

- Review: `reviews/2026-12-04-security-review.md`
- Fixed during review: added lockouts for backoffice login and pairing-code guessing, and a stricter static path check (both covered by tests).
- Accepted for the demo: HTTP on the LAN, public demo PINs, the first-run password printed to the console, no audit log table.
