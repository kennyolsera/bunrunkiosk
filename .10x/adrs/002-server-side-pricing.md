# ADR-002: All pricing and discounts are computed on the server

**Status:** Accepted
**Date:** 2026-12-04
**Feature:** backoffice
**Author:** 10x-Team (Architect + Staff Engineer)

## Context
Campaigns (scheduled PCT, AMOUNT and BXGY), vouchers and manual discounts must give the same result on the kiosk and the cashier, and in reports. Prices change in the backoffice at any time.

## Decision
- The pricing engine lives only in `server/src/pricing.js`.
- Devices call `POST /api/quote` with the cart whenever it changes (LAN round trip, debounced) and display what the server returns.
- When an order is placed the server re-prices it and stores the result. Kiosk card and QRIS orders include the paid amount; a mismatch returns 409 with a fresh quote.

## Alternatives Considered
| Alternative | Pros | Cons | Why Not |
|---|---|---|---|
| Duplicate the engine in Java (device) and JS (server) | Works offline, no round trip | Two implementations drift; reports can disagree with receipts | Correctness matters more than offline pricing for a LAN demo |
| Devices compute, server trusts | Simplest | Any device bug or tampering corrupts revenue | Unacceptable even for a demo |

## Consequences
### Positive
- One implementation, unit-tested in one place.

### Negative
- Devices cannot take new orders while the server is unreachable.

### Risks
- Quote latency on a slow Wi-Fi network. Mitigation: debounce, show the last good quote with a "Updating…" state, and block Pay until the quote matches the cart.
