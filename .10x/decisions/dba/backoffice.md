# DBA: backoffice

- SQLite through `node:sqlite` (DatabaseSync), WAL, foreign keys on, busy_timeout 3 s. One file: `server/data/bunrun.db`.
- Schema: see spec section 3. Money is integer rupiah; timestamps are epoch ms.
- Indexes: orders(created_at), orders(status), order_lines(order_id), payments(order_id), payments(at).
  Report queries filter on created_at, cancelled_at or at ranges, and scale fine for a single store.
- Writes that touch more than one table use `db.tx()` (BEGIN IMMEDIATE), as do order creation, payment, cancel, refund, option-group save and campaign save.
- Order lines snapshot name, option, unit price, category and campaign, so deleting products keeps history intact. Staff are deactivated, never deleted.
- Vouchers with usage are deactivated, never deleted.
- Migrations: the schema uses CREATE IF NOT EXISTS only. A future column change would need an explicit migration step (none yet).
