# Staff Engineer: backoffice

- **Server:** CommonJS, no dependencies. Every write happens in an explicit `BEGIN IMMEDIATE` / `COMMIT` transaction helper. All SQL is parameterised.
- **Errors:** `throw httpError(status, code, message)` and a single handler turns it into JSON.
- **Money:** integers only, rounding with `Math.round` at the line and tax steps (documented in pricing.js).
- **Backoffice JS:**
  - one `api()` fetch helper
  - `h()` element builder (no innerHTML with data, to avoid XSS)
  - hash routing
  - one module per screen group inside `app.js` (kept in one file for zero-build simplicity)
- **Android:**
  - `BaseActivity` helpers stay
  - new `Theme` constants follow DESIGN.md
  - no emoji in UI copy except product pictures
  - no endless animations
- **Comments:** only where the why is not obvious (antislop-code).
