# Senior Engineer: approach notes

- **PIN lookup:** HMAC-SHA256(secret, pin) with a unique index, so login is a single indexed query and duplicate PINs are rejected at save time. Passwords use scrypt with a per-user salt.
- **Tokens:** 32 random bytes, hex. The server stores only SHA-256 of the token.
- **Pricing rounding:** each line's discount is rounded to whole rupiah. The order discount is rounded once. Tax is rounded once.
- **Refund amount for k units of a line:** round(k × (unit − lineDiscount/qty) × (1 − orderDisc/taxableBeforeOrderDisc) × (1 + tax%)), capped at what is left of the order total minus refunds.
- **Expected cash:** float + Σ cash payments (amount, not tendered) − Σ cash refunds + Σ pay-in − Σ pay-out.
- **Sync payload:** today's orders (local midnight onwards) plus any order that is still open, compact JSON. A version counter in settings is bumped on every order write.
- **Android quote debounce:** 250 ms after the last cart change. Pay stays disabled while a quote is in flight or stale.
