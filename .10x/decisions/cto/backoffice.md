# CTO: backoffice

## Problem
Menu, prices, staff and promotions are fixed in the Android code, and there is nowhere to see reports. The user wants a web backoffice that manages these and feeds the kiosk, cashier, kitchen display and order ready board.

## Verdict
Build. Demo scope (user answer, 2026-12-04):
- sample data and simple PIN/password logins are acceptable
- runs on a store Wi-Fi network; no internet dependency is required
- no real payment provider, no multi-outlet support, no production security hardening

- 2026-12-04, Q2: the server runs **on a laptop on the store Wi-Fi** (user choice A). One command starts it. The backoffice is served at http://LAPTOP-IP:8080 and data persists in a local file. This replaces the Android tablet hub as the source of truth. Rejected: Android-hosted server (hard to build and change, data stuck on a tablet) and cloud (hosting and internet are overkill for a demo).

- 2026-12-04, Q3: staff access = **role PINs + paired screens** (user choice A):
  - managers sign in to the web backoffice with email and password and have full access
  - cashier and kitchen staff sign in on tablets with a 4-digit PIN; their role decides which device role they may open
  - kiosk and ready board have no login; each is paired once with a code generated in the backoffice
  - sensitive cashier actions (cancelling a paid order, large manual discounts) need a manager PIN
  - every order records which staff member took it, and who cancelled it
  - Rejected: backoffice-only login (no accountability) and per-permission matrix (too much for a demo)

- 2026-12-04, Q4: promotions = **three tools** (user choice A):
  - **Campaign:** named and scheduled (date range, weekdays, hours), applied automatically. Rule is % off or Rp off on selected products or categories, or buy X get Y free. Shown on the kiosk as a banner and as a struck-through price.
  - **Voucher:** code entered at the kiosk or by the cashier. % off or Rp off the order total, with minimum spend, validity dates and a usage limit.
  - **Manual discount:** applied by the cashier, % off or Rp off the order with a reason. Above 10% needs a manager PIN.
  - **Combining:** each item gets the single best campaign; at most one voucher per order; a manual discount replaces a voucher (they don't stack).
  - Rejected: vouchers and manual discounts only (no scheduled promos); bundles, stacking and loyalty (too complex for a demo)

- 2026-12-04, Q5: reports = **standard set + shifts and cash drawer** (user choice C):
  - today dashboard, sales (by day and hour, by channel, eat in vs take away), products (best/worst sellers, categories), payments (by method, declines, cancels), promotions (usage and cost), staff (orders, sales, cancels, manual discounts), kitchen (average prep time, late orders over 8 min, busy hours)
  - shift report: opening float, expected cash vs counted cash, difference per shift
  - date-range filter and CSV export on every report
  - This adds shift open and close to the cashier screen.

- 2026-12-04, Q6: cashier scope = **focused counter workflow + held orders, split payment, item refunds** (user choice C):
  - PIN sign-in, then open a shift with a starting float
  - order entry (menu + current order), eat in / take away, voucher, manual discount, charge (cash, card, QRIS, e-wallet)
  - always-visible queue: "To pay" (kiosk pay-at-counter orders) and "Ready to hand over"
  - order lookup (today, by number): reprint, cancel (manager PIN if paid), refund individual items (manager PIN)
  - hold/park an order and recall it later
  - split payment across two or more methods
  - cash drawer pay-in / pay-out with a reason
  - close shift: count cash by denomination, compare expected vs counted, show shift summary
  - lock / switch cashier without closing the shift
  - no revenue stats or reports on the cashier (they move to the backoffice)

## Open
- Design approval (sections presented one at a time)
