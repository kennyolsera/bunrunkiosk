# Architect: backoffice

See the spec `specs/2026-12-04-backoffice-design.md`, ADR-001 (laptop server) and ADR-002 (server-side pricing).

## Components
- `server/server.js`: http server, router, static files
- `server/src/db.js`: schema, migrations, seed
- `server/src/auth.js`: passwords, PIN lookup, tokens, sessions, pairing
- `server/src/pricing.js`: pure pricing functions, unit-tested
- `server/src/orders.js`: order, payment, refund, shift logic in SQLite transactions
- `server/src/reports.js`: report queries and CSV
- `server/src/api-device.js`, `server/src/api-admin.js`: HTTP handlers
- `server/public/admin/`: SPA. `server/public/board.html`: TV board
- Android: `Api` (HTTP), `Sync` (polling, cache, listeners), `Catalog`, `Order`, `Quote`, `SetupActivity`, role activities

## Boundaries
- Devices never compute money. They render the server's quote and order objects.
- The backoffice never talks to devices directly. Everything goes through the DB, and devices see changes through `/api/sync` (catalogVersion).

## Failure modes
- **Server down:** devices show offline, the kiosk pauses ordering, the cashier cannot charge (it can still view the cached queue).
- **Price changed between quote and pay (kiosk):** 409, re-quote, customer pays the difference flow (pay again with the new total).
- **Duplicate submit:** each order request carries a client `requestId`, and the server returns the existing order if it has seen that requestId.
