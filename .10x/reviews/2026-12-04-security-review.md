# Security review: store server, backoffice, device API

**Date:** 2026-12-04. **Scope:** demo on a trusted store LAN.

## Threat model (short)
- **Assets:** order and payment records, staff credentials, the price and promotion configuration, the cash drawer accounting.
- **Actors:** a curious customer at the kiosk, a staff member exceeding their role, a guest device on the Wi-Fi.

## Controls in place
| Risk | Control |
|---|---|
| SQL injection | All SQL is parameterised. Table and column names come only from code |
| XSS in the backoffice and board | DOM is built with textContent (no innerHTML with data). Strict CSP: `script-src 'self'`, `style-src 'self'`, `frame-ancestors 'none'` |
| CSRF on the backoffice | HttpOnly `SameSite=Strict` session cookie. POST and PUT must be `application/json`. DELETE cannot be sent cross-site without a preflight |
| Stolen database file | Passwords use scrypt with a salt. PINs are keyed HMAC with the secret in the DB. Device and session tokens are stored as SHA-256 only |
| Brute force | Staff PIN: 5 failures lock that device for 30 s. Backoffice password: 8 failures per IP lock for 60 s. Pairing code: 10 failures per IP lock for 5 min, and codes are single-use and expire in 10 min |
| Role abuse | Staff sessions are bound to the device they signed in on. The staff role must match the device role. Kiosks cannot apply manual discounts or call staff endpoints. Refunds, paid cancels and discounts above the threshold need a server-verified manager PIN, and the approver is recorded |
| Tampered prices | The server re-prices every order. Payment totals must equal the server total (409 otherwise) |
| Lost tablet | Unpair revokes the device token and ends its staff sessions |
| Path traversal | Static files are confined to `public/` (tested) |
| Oversized requests | Bodies are capped at 1 MB |

## Residual risks (accepted for the demo, documented in RUNBOOK)
- Plain HTTP on the LAN, so tokens and PINs travel unencrypted. Production would need TLS.
- The first-run manager password is printed to the console, and the demo PINs (9999, 1111, 2222) are public in the README. Change them in Staff.
- 4-digit PINs are weak by nature. The lockout limits online guessing only.
- Device tokens sit in Android SharedPreferences (app-private, unencrypted).
- No audit log table beyond what the orders and payments record (who sold, cancelled, refunded or approved).

## Verdict
Fit for a demo on a trusted network. Not production-ready without TLS, proper credential provisioning and an audit log.
