'use strict';

const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');

// node:sqlite is still flagged experimental on Node 22/24 and prints a warning on load.
// We depend on it on purpose (ADR-001), so silence that one warning only.
const emitWarning = process.emitWarning;
process.emitWarning = function (warning, ...rest) {
  const type = typeof rest[0] === 'string' ? rest[0] : rest[0] && rest[0].type;
  if (type === 'ExperimentalWarning' && /sqlite/i.test(String(warning))) return;
  return emitWarning.call(process, warning, ...rest);
};
const { DatabaseSync } = require('node:sqlite');

const SCHEMA = `
CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS categories(
  id INTEGER PRIMARY KEY, name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0, active INTEGER NOT NULL DEFAULT 1);
CREATE TABLE IF NOT EXISTS option_groups(id INTEGER PRIMARY KEY, name TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS options(
  id INTEGER PRIMARY KEY, group_id INTEGER NOT NULL REFERENCES option_groups(id) ON DELETE CASCADE,
  label TEXT NOT NULL, extra INTEGER NOT NULL DEFAULT 0, sort INTEGER NOT NULL DEFAULT 0);
CREATE TABLE IF NOT EXISTS products(
  id INTEGER PRIMARY KEY, category_id INTEGER NOT NULL REFERENCES categories(id),
  name TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', price INTEGER NOT NULL,
  picture TEXT NOT NULL DEFAULT '', option_group_id INTEGER REFERENCES option_groups(id) ON DELETE SET NULL,
  popular INTEGER NOT NULL DEFAULT 0, active INTEGER NOT NULL DEFAULT 1, sort INTEGER NOT NULL DEFAULT 0);
CREATE TABLE IF NOT EXISTS staff(
  id INTEGER PRIMARY KEY, name TEXT NOT NULL,
  role TEXT NOT NULL CHECK(role IN ('manager','cashier','kitchen')),
  pin_lookup TEXT UNIQUE, email TEXT UNIQUE, password_hash TEXT,
  active INTEGER NOT NULL DEFAULT 1, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS devices(
  id INTEGER PRIMARY KEY, name TEXT NOT NULL,
  role TEXT NOT NULL CHECK(role IN ('kiosk','cashier','kitchen','board')),
  token_hash TEXT UNIQUE NOT NULL, paired_at INTEGER NOT NULL, last_seen INTEGER,
  revoked INTEGER NOT NULL DEFAULT 0);
CREATE TABLE IF NOT EXISTS pairing_codes(
  code TEXT PRIMARY KEY, role TEXT NOT NULL, name TEXT NOT NULL, expires_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS sessions(
  token_hash TEXT PRIMARY KEY, kind TEXT NOT NULL CHECK(kind IN ('admin','staff')),
  staff_id INTEGER NOT NULL REFERENCES staff(id), device_id INTEGER REFERENCES devices(id),
  expires_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS campaigns(
  id INTEGER PRIMARY KEY, name TEXT NOT NULL,
  type TEXT NOT NULL CHECK(type IN ('PCT','AMOUNT','BXGY')),
  value INTEGER NOT NULL DEFAULT 0, buy_qty INTEGER NOT NULL DEFAULT 0, get_qty INTEGER NOT NULL DEFAULT 0,
  starts_on TEXT, ends_on TEXT, days TEXT NOT NULL DEFAULT '1234567', start_time TEXT, end_time TEXT,
  banner TEXT NOT NULL DEFAULT '', active INTEGER NOT NULL DEFAULT 1);
CREATE TABLE IF NOT EXISTS campaign_targets(
  campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
  product_id INTEGER REFERENCES products(id) ON DELETE CASCADE,
  category_id INTEGER REFERENCES categories(id) ON DELETE CASCADE);
CREATE TABLE IF NOT EXISTS vouchers(
  id INTEGER PRIMARY KEY, code TEXT UNIQUE NOT NULL, type TEXT NOT NULL CHECK(type IN ('PCT','AMOUNT')),
  value INTEGER NOT NULL, min_spend INTEGER NOT NULL DEFAULT 0, max_uses INTEGER,
  used_count INTEGER NOT NULL DEFAULT 0, valid_from TEXT, valid_to TEXT, active INTEGER NOT NULL DEFAULT 1);
CREATE TABLE IF NOT EXISTS shifts(
  id INTEGER PRIMARY KEY, device_id INTEGER NOT NULL REFERENCES devices(id),
  opened_by INTEGER NOT NULL REFERENCES staff(id), opened_at INTEGER NOT NULL, opening_float INTEGER NOT NULL,
  closed_by INTEGER REFERENCES staff(id), closed_at INTEGER, counted_cash INTEGER, expected_cash INTEGER,
  note TEXT);
CREATE TABLE IF NOT EXISTS cash_movements(
  id INTEGER PRIMARY KEY, shift_id INTEGER NOT NULL REFERENCES shifts(id),
  type TEXT NOT NULL CHECK(type IN ('IN','OUT')), amount INTEGER NOT NULL, reason TEXT NOT NULL,
  staff_id INTEGER NOT NULL REFERENCES staff(id), at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS orders(
  id INTEGER PRIMARY KEY, request_id TEXT UNIQUE, number TEXT NOT NULL,
  source TEXT NOT NULL CHECK(source IN ('KIOSK','COUNTER')), order_type TEXT NOT NULL,
  status TEXT NOT NULL CHECK(status IN ('AWAITING_PAYMENT','PREPARING','READY','COLLECTED','CANCELLED')),
  created_at INTEGER NOT NULL, paid_at INTEGER, ready_at INTEGER, collected_at INTEGER, cancelled_at INTEGER,
  staff_id INTEGER REFERENCES staff(id), device_id INTEGER REFERENCES devices(id), shift_id INTEGER REFERENCES shifts(id),
  subtotal INTEGER NOT NULL, campaign_discount INTEGER NOT NULL DEFAULT 0,
  voucher_id INTEGER REFERENCES vouchers(id), voucher_code TEXT, voucher_discount INTEGER NOT NULL DEFAULT 0,
  manual_discount INTEGER NOT NULL DEFAULT 0, manual_reason TEXT, manual_approved_by INTEGER REFERENCES staff(id),
  tax INTEGER NOT NULL, total INTEGER NOT NULL, refunded INTEGER NOT NULL DEFAULT 0,
  cancel_reason TEXT, cancelled_by INTEGER REFERENCES staff(id));
CREATE INDEX IF NOT EXISTS idx_orders_created ON orders(created_at);
CREATE INDEX IF NOT EXISTS idx_orders_status ON orders(status);
CREATE TABLE IF NOT EXISTS order_lines(
  id INTEGER PRIMARY KEY, order_id INTEGER NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
  product_id INTEGER, option_id INTEGER, category_id INTEGER, name TEXT NOT NULL, option_label TEXT,
  picture TEXT NOT NULL DEFAULT '', unit_price INTEGER NOT NULL, qty INTEGER NOT NULL,
  line_discount INTEGER NOT NULL DEFAULT 0, campaign_id INTEGER, campaign_name TEXT,
  refunded_qty INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS idx_lines_order ON order_lines(order_id);
CREATE TABLE IF NOT EXISTS payments(
  id INTEGER PRIMARY KEY, order_id INTEGER NOT NULL REFERENCES orders(id), shift_id INTEGER REFERENCES shifts(id),
  method TEXT NOT NULL, kind TEXT NOT NULL CHECK(kind IN ('PAYMENT','REFUND')), amount INTEGER NOT NULL,
  tendered INTEGER, change_due INTEGER, ref TEXT, reason TEXT, staff_id INTEGER REFERENCES staff(id),
  at INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS idx_payments_order ON payments(order_id);
CREATE INDEX IF NOT EXISTS idx_payments_at ON payments(at);
CREATE TABLE IF NOT EXISTS payment_attempts(
  id INTEGER PRIMARY KEY, device_id INTEGER, method TEXT NOT NULL, amount INTEGER NOT NULL,
  outcome TEXT NOT NULL, reason TEXT, at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS held_orders(
  id INTEGER PRIMARY KEY, label TEXT NOT NULL, cart TEXT NOT NULL, staff_id INTEGER REFERENCES staff(id),
  device_id INTEGER REFERENCES devices(id), created_at INTEGER NOT NULL);
`;

const DEFAULT_SETTINGS = {
  store_name: 'Bun & Run',
  tax_pct: '10',
  warn_minutes: '4',
  late_minutes: '8',
  manual_pin_above_pct: '10',
  order_counter: '100',
  catalog_version: '1',
  sync_version: '1',
};

let db = null;

function open(file) {
  if (file !== ':memory:') fs.mkdirSync(path.dirname(file), { recursive: true });
  db = new DatabaseSync(file);
  db.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 3000;');
  db.exec(SCHEMA);
  const put = db.prepare('INSERT OR IGNORE INTO settings(key, value) VALUES (?, ?)');
  for (const [k, v] of Object.entries(DEFAULT_SETTINGS)) put.run(k, v);
  put.run('hmac_secret', crypto.randomBytes(32).toString('hex'));
  return db;
}

function get() {
  if (!db) throw new Error('database not opened');
  return db;
}

/** Runs fn inside one write transaction. Do not nest. */
function tx(fn) {
  db.exec('BEGIN IMMEDIATE');
  try {
    const result = fn();
    db.exec('COMMIT');
    return result;
  } catch (e) {
    db.exec('ROLLBACK');
    throw e;
  }
}

function all(sql, ...params) {
  return db.prepare(sql).all(...params);
}

function one(sql, ...params) {
  return db.prepare(sql).get(...params);
}

function run(sql, ...params) {
  return db.prepare(sql).run(...params);
}

function setting(key) {
  const row = one('SELECT value FROM settings WHERE key = ?', key);
  return row ? row.value : undefined;
}

function setSetting(key, value) {
  run('INSERT INTO settings(key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value', key, String(value));
}

function settingsObject() {
  return {
    storeName: setting('store_name'),
    taxPct: Number(setting('tax_pct')),
    warnMinutes: Number(setting('warn_minutes')),
    lateMinutes: Number(setting('late_minutes')),
    manualPinAbovePct: Number(setting('manual_pin_above_pct')),
  };
}

function bump(key) {
  const next = Number(setting(key)) + 1;
  setSetting(key, next);
  return next;
}

module.exports = { open, get, tx, all, one, run, setting, setSetting, settingsObject, bump };
