# EM: backoffice build plan

Ordered tasks. Each one is verified before the next starts.

1. **Server core:** schema, seed, router, static files, auth (admin, device pairing, staff PIN), settings. Verify with `node --test`.
2. **Pricing engine + quote:** campaigns (PCT, AMOUNT, BXGY, schedule), vouchers, manual discount, tax. Unit tests.
3. **Orders API:** create (kiosk / counter, payments[]), pay, status, cancel, refund lines, held orders, sync, board, payment attempts. Shifts and cash movements. API flow tests.
4. **Admin API + reports + CSV.** Tests.
5. **Backoffice UI:** shell, overview, orders, menu CRUD, promotions, staff, devices, reports, settings. Headless-Chrome screenshots.
6. **Android core:** Api, Sync, Catalog, Order/Quote models, Setup (pairing), device menu (manager PIN), remove the hub code.
7. **Android roles:** kiosk on the server catalog and quote (banner, promo prices, voucher); kitchen and board with PIN and auth; antislop clean-up.
8. **Android cashier redesign** (spec section 8).
9. **QA + security review, docs (README, runbook), CI** (server tests + server zip artifact + APK).

Risks: the size of the Android rewrite (no real SDK here, so stub type-check only), and the Node 22/24 `node:sqlite` API differences (only DatabaseSync is used).
