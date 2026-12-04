# Backoffice + store server: design

**Status:** Approved. The user delegated the remaining design sections ("recommend it and build it completely").
**Feature slug:** `backoffice`

## 1. Goal
Managers run the store from a web backoffice: products, staff, discounts, vouchers, campaigns and reports. The kiosk, cashier, kitchen display and order board all run on that data. The cashier app becomes a counter-operations tool only.

## 2. Architecture
- **Store server:** one Node.js program (`server/`, Node 22.13+, no npm dependencies) on a laptop on the store Wi-Fi, port 8080.
  - storage: built-in `node:sqlite`, file `server/data/bunrun.db`
  - `/admin`: backoffice SPA (static HTML/CSS/JS)
  - `/admin/api/*`: backoffice JSON API (manager cookie session)
  - `/api/*`: device JSON API (device token, plus a staff token for cashier and kitchen actions)
  - `/board` and `/api/board`: public order-status page for TVs (order numbers only)
- **Android app:** pairs once with the server and then runs the role the backoffice assigned. The tablet hub and standalone modes are removed (see ADR-001).
- **Server-side pricing:** every price, discount and total comes from the server's pricing engine. Devices call `/api/quote` while the cart changes, and the server re-prices again when the order is placed (ADR-002).
- **Updates:** devices poll `/api/sync` every 1.5 s. `catalogVersion` tells them when to re-download the menu.

## 3. Data model (SQLite)
| Table | Purpose |
|---|---|
| settings | store name, tax %, late/warn minutes, manual-discount PIN threshold %, order counter, catalog version, HMAC secret |
| categories | name, sort, active |
| option_groups, options | e.g. "Meal" (Item only +0, Meal +20000, Large meal +28000) |
| products | category, name, description, price, picture (emoji used as a product image), option group, popular, active, sort |
| staff | name, role (manager / cashier / kitchen), pin_lookup (HMAC, unique), email + scrypt password (managers), active |
| devices | name, role (kiosk / cashier / kitchen / board), token hash, last_seen, revoked |
| pairing_codes | 6-digit code, role, name, expiry (10 min) |
| sessions | token hash, kind (admin / staff), staff, device, expiry |
| campaigns + campaign_targets | type PCT / AMOUNT / BXGY, value, buy/get qty, date range, weekday mask, time window, banner text, active; targets = products and/or categories |
| vouchers | code, PCT / AMOUNT, value, min spend, max uses, used count, valid from/to, active |
| orders | number, source (KIOSK / COUNTER), type, status, timestamps, staff, device, shift, subtotal, campaign discount, voucher, manual discount (+reason, approver), tax, total, refunded total, cancel reason/by |
| order_lines | product, option, name/option snapshot, unit price, qty, line discount, campaign, refunded qty |
| payments | order, shift, method, kind (PAYMENT / REFUND), amount, tendered, change, ref, staff |
| payment_attempts | declines, timeouts and cancels from the payment simulator (for the payments report) |
| held_orders | label, cart JSON, staff, device |
| shifts, cash_movements | float, open/close, counted, expected; pay-in / pay-out with reason |

Money is integer rupiah. Timestamps are epoch ms. Reports group by the server's local time.

## 4. Pricing engine (server/src/pricing.js)
1. Unit price = product price + option extra.
2. For each line, consider every campaign active now (date range, weekday, time window) that targets the product or its category. Value: PCT = unit × v% × qty; AMOUNT = min(v, unit) × qty; BXGY = floor(qty / (buy + get)) × get × unit. Pick the single best.
3. Order discount on (subtotal − campaign discounts):
   - manual (PCT / AMOUNT, with reason) **replaces** a voucher
   - otherwise one voucher, if active, in date, under its use limit, and meeting minimum spend
   - a manual discount above the threshold % needs an approving manager PIN
4. Tax = round(taxable × tax%). Total = taxable + tax.
5. The voucher is only counted as used when the order is paid.

## 5. Order flows
- **Kiosk pays by card or QRIS:** quote → PaymentSim → `POST /api/orders` with the payment → server re-prices. If the total differs, it returns 409 with a fresh quote and the kiosk asks the customer to pay the new amount.
- **Kiosk "pay at counter":** the order is created AWAITING_PAYMENT and the cashier collects it with `POST /api/orders/:id/pay` (payments[]).
- **Counter:** the cashier builds the cart, then collects one or more payments (split), then sends `POST /api/orders` with payments[]. The server checks the payments cover the total and that a shift is open.
- **Status flow:** PREPARING → READY (kitchen bump) → COLLECTED (cashier hand-over). Kitchen recall sets READY → PREPARING.
- **Cancel:** an unpaid order can be cancelled freely. A paid order needs a manager PIN and refunds every payment by its own method.
- **Item refund:** choose lines and quantities. The amount is the line's net share (after line and order discounts) plus tax. It needs a manager PIN and is refunded to a method the cashier chooses.
- **Held orders:** a cart saved on the server with a label, and deleted when recalled.

## 6. Access
- **Backoffice:** manager email + password, HttpOnly SameSite=Strict cookie, 12 h.
- **Devices:** a manager creates a pairing code for a role. The device enters the server address and code and receives a device token.
- **Cashier and kitchen devices:** staff sign in by PIN, and the role must match the device (managers may use either). Five wrong PINs lock that device for 30 s.
- **Manager approval:** sent as `approvalPin` and checked server-side. The approving manager is recorded.
- **Device menu:** long-pressing the store name on any device asks for a manager PIN, then offers unpair or change server.

## 7. Backoffice screens
- **Today:** Overview (late kitchen orders, orders waiting for payment, open shifts with expected cash, today's totals), Orders (search and detail).
- **Menu:** Products, Categories, Options.
- **Promotions:** Campaigns, Vouchers.
- **People & devices:** Staff, Devices (pair / rename / revoke).
- **Reports:** Sales, Products, Payments, Promotions, Staff, Kitchen, Shifts. Every report has a date range and CSV export.
- **Settings.**

## 8. Cashier screen (counter operations only)
- **Sign-in:** PIN sign-in, then open a shift with a float if none is open on this device.
- **Layout:** queue column (To pay, Ready), menu (category tabs + text tiles), and the ticket (type switch, lines, voucher, discount, hold, totals, Pay).
- **Pay:** cash with quick tender and change, plus card, QRIS and e-wallet through PaymentSim. Split payment until nothing remains.
- **Find order (today):** reprint, cancel, refund items.
- **Held orders:** list and recall.
- **Shift menu:** pay-in, pay-out, close shift with a denomination count showing expected vs counted.
- **Lock / switch cashier.**
- Removed: revenue statistics (now in backoffice reports).

## 9. Errors
- Devices show a non-blocking "offline" notice. The kiosk pauses ordering while offline.
- A 401 on the device token clears the pairing and returns the device to setup.
- Server errors are JSON `{error, message}` with HTTP 400 / 401 / 403 / 404 / 409.

## 10. Testing
- `node --test` covers the pricing engine and API flows (pair, login, quote, order, split pay, refund, cancel, shift close, reports).
- The Android code is type-checked against API stubs, and CI builds the APK.
- Backoffice screenshots are taken with headless Chrome.

## Out of scope
Multiple outlets, real payment providers, receipt printers, cloud hosting, inventory, loyalty.
