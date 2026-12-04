'use strict';

const db = require('./db');
const { httpError } = require('./http');
const orders = require('./orders');

const DAY = 86_400_000;
const LOCAL_DAY = "strftime('%Y-%m-%d', o.created_at / 1000, 'unixepoch', 'localtime')";
const LOCAL_HOUR = "CAST(strftime('%H', o.created_at / 1000, 'unixepoch', 'localtime') AS INTEGER)";
const SOLD = "o.paid_at IS NOT NULL AND o.status != 'CANCELLED'";

function today() {
  const d = new Date();
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

function range(q) {
  const re = /^\d{4}-\d{2}-\d{2}$/;
  const from = q.from || today();
  const to = q.to || from;
  if (!re.test(from) || !re.test(to)) throw httpError(400, 'BAD_DATE', 'Dates must look like 2026-12-04.');
  const start = new Date(`${from}T00:00:00`).getTime();
  const end = new Date(`${to}T00:00:00`).getTime() + DAY;
  if (!(end > start)) throw httpError(400, 'BAD_RANGE', 'The end date is before the start date.');
  if (end - start > 370 * DAY) throw httpError(400, 'BAD_RANGE', 'Pick a range of one year or less.');
  return { from, to, start, end };
}

const pct = (part, whole) => (whole > 0 ? Math.round((part / whole) * 1000) / 10 : 0);

// ---------------------------------------------------------------- reports
function sales(r) {
  const byDay = db.all(`SELECT ${LOCAL_DAY} AS day, COUNT(*) AS orders, SUM(o.subtotal) AS gross,
                          SUM(o.campaign_discount + o.voucher_discount + o.manual_discount) AS discounts,
                          SUM(o.tax) AS tax, SUM(o.total) AS total, SUM(o.refunded) AS refunds
                        FROM orders o WHERE ${SOLD} AND o.created_at >= ? AND o.created_at < ? GROUP BY day ORDER BY day`,
    r.start, r.end).map((d) => ({ ...d, net: d.total - d.refunds }));
  const byHour = db.all(`SELECT ${LOCAL_HOUR} AS hour, COUNT(*) AS orders, SUM(o.total - o.refunded) AS net
                         FROM orders o WHERE ${SOLD} AND o.created_at >= ? AND o.created_at < ? GROUP BY hour ORDER BY hour`,
    r.start, r.end);
  const byChannel = db.all(`SELECT o.source AS channel, COUNT(*) AS orders, SUM(o.total - o.refunded) AS net
                            FROM orders o WHERE ${SOLD} AND o.created_at >= ? AND o.created_at < ? GROUP BY o.source`, r.start, r.end);
  const byType = db.all(`SELECT o.order_type AS orderType, COUNT(*) AS orders, SUM(o.total - o.refunded) AS net
                         FROM orders o WHERE ${SOLD} AND o.created_at >= ? AND o.created_at < ? GROUP BY o.order_type`, r.start, r.end);
  const totals = byDay.reduce((t, d) => {
    for (const k of ['orders', 'gross', 'discounts', 'tax', 'total', 'refunds', 'net']) t[k] += d[k];
    return t;
  }, { orders: 0, gross: 0, discounts: 0, tax: 0, total: 0, refunds: 0, net: 0 });
  totals.averageOrder = totals.orders ? Math.round(totals.net / totals.orders) : 0;
  return { totals, byDay, byHour, byChannel, byType, csv: byDay };
}

function products(r) {
  const lines = db.all(`SELECT l.product_id, l.name, l.category_id, l.unit_price, l.qty, l.refunded_qty, l.line_discount,
                          c.name AS category
                        FROM order_lines l JOIN orders o ON o.id = l.order_id LEFT JOIN categories c ON c.id = l.category_id
                        WHERE ${SOLD} AND o.created_at >= ? AND o.created_at < ?`, r.start, r.end);
  const byProduct = new Map();
  const byCategory = new Map();
  for (const l of lines) {
    const sold = l.qty - l.refunded_qty;
    const revenue = Math.round(((l.unit_price * l.qty - l.line_discount) * sold) / l.qty);
    const key = l.product_id ?? l.name;
    const p = byProduct.get(key) || { product: l.name, category: l.category || 'Removed category', quantity: 0, revenue: 0 };
    p.quantity += sold;
    p.revenue += revenue;
    byProduct.set(key, p);
    const cname = l.category || 'Removed category';
    const c = byCategory.get(cname) || { category: cname, quantity: 0, revenue: 0 };
    c.quantity += sold;
    c.revenue += revenue;
    byCategory.set(cname, c);
  }
  const total = [...byProduct.values()].reduce((s, p) => s + p.revenue, 0);
  const rows = [...byProduct.values()].sort((a, b) => b.revenue - a.revenue).map((p) => ({ ...p, share: pct(p.revenue, total) }));
  const unsold = db.all(`SELECT p.name, c.name AS category FROM products p JOIN categories c ON c.id = p.category_id
                         WHERE p.active = 1 AND p.id NOT IN (
                           SELECT l.product_id FROM order_lines l JOIN orders o ON o.id = l.order_id
                           WHERE ${SOLD} AND o.created_at >= ? AND o.created_at < ? AND l.product_id IS NOT NULL)
                         ORDER BY c.sort, p.sort`, r.start, r.end);
  return {
    rows,
    categories: [...byCategory.values()].sort((a, b) => b.revenue - a.revenue).map((c) => ({ ...c, share: pct(c.revenue, total) })),
    unsold,
    csv: rows,
  };
}

function payments(r) {
  const byMethod = db.all(`SELECT method,
                             SUM(CASE WHEN kind = 'PAYMENT' THEN 1 ELSE 0 END) AS payments,
                             SUM(CASE WHEN kind = 'PAYMENT' THEN amount ELSE 0 END) AS paid,
                             SUM(CASE WHEN kind = 'REFUND' THEN 1 ELSE 0 END) AS refundCount,
                             SUM(CASE WHEN kind = 'REFUND' THEN amount ELSE 0 END) AS refunded
                           FROM payments WHERE at >= ? AND at < ? GROUP BY method ORDER BY paid DESC`, r.start, r.end)
    .map((m) => ({ ...m, net: m.paid - m.refunded }));
  const failed = db.all(`SELECT method, outcome, COUNT(*) AS attempts, SUM(amount) AS amount
                         FROM payment_attempts WHERE at >= ? AND at < ? GROUP BY method, outcome ORDER BY method, outcome`,
    r.start, r.end);
  const cancelled = db.one(`SELECT COUNT(*) AS orders, COALESCE(SUM(total), 0) AS value FROM orders
                            WHERE status = 'CANCELLED' AND cancelled_at >= ? AND cancelled_at < ?`, r.start, r.end);
  return { byMethod, failed, cancelled, csv: byMethod };
}

function promotions(r) {
  const campaigns = db.all(`SELECT l.campaign_name AS campaign, COUNT(DISTINCT l.order_id) AS orders, SUM(l.line_discount) AS discount
                            FROM order_lines l JOIN orders o ON o.id = l.order_id
                            WHERE ${SOLD} AND l.campaign_id IS NOT NULL AND o.created_at >= ? AND o.created_at < ?
                            GROUP BY l.campaign_id, l.campaign_name ORDER BY discount DESC`, r.start, r.end);
  const vouchers = db.all(`SELECT o.voucher_code AS voucher, COUNT(*) AS orders, SUM(o.voucher_discount) AS discount
                           FROM orders o WHERE ${SOLD} AND o.voucher_code IS NOT NULL AND o.created_at >= ? AND o.created_at < ?
                           GROUP BY o.voucher_code ORDER BY discount DESC`, r.start, r.end);
  const manual = db.all(`SELECT o.number, s.name AS cashier, a.name AS approvedBy, o.manual_reason AS reason,
                           o.manual_discount AS discount, o.created_at AS at
                         FROM orders o LEFT JOIN staff s ON s.id = o.staff_id LEFT JOIN staff a ON a.id = o.manual_approved_by
                         WHERE ${SOLD} AND o.manual_discount > 0 AND o.created_at >= ? AND o.created_at < ?
                         ORDER BY o.created_at`, r.start, r.end);
  const csv = [
    ...campaigns.map((c) => ({ type: 'Campaign', name: c.campaign, orders: c.orders, discount: c.discount })),
    ...vouchers.map((v) => ({ type: 'Voucher', name: v.voucher, orders: v.orders, discount: v.discount })),
    ...(manual.length ? [{ type: 'Manual discount', name: 'All cashiers', orders: manual.length, discount: manual.reduce((s, m) => s + m.discount, 0) }] : []),
  ];
  return { campaigns, vouchers, manual, csv };
}

function staff(r) {
  const rows = db.all(`SELECT s.id, s.name, s.role,
      (SELECT COUNT(*) FROM orders o WHERE o.staff_id = s.id AND ${SOLD} AND o.created_at >= ? AND o.created_at < ?) AS orders,
      (SELECT COALESCE(SUM(o.total - o.refunded), 0) FROM orders o WHERE o.staff_id = s.id AND ${SOLD} AND o.created_at >= ? AND o.created_at < ?) AS sales,
      (SELECT COUNT(*) FROM orders o WHERE o.cancelled_by = s.id AND o.cancelled_at >= ? AND o.cancelled_at < ?) AS cancels,
      (SELECT COALESCE(SUM(p.amount), 0) FROM payments p WHERE p.staff_id = s.id AND p.kind = 'REFUND' AND p.at >= ? AND p.at < ?) AS refunds,
      (SELECT COUNT(*) FROM orders o WHERE o.staff_id = s.id AND o.manual_discount > 0 AND ${SOLD} AND o.created_at >= ? AND o.created_at < ?) AS manualDiscounts,
      (SELECT COALESCE(SUM(o.manual_discount), 0) FROM orders o WHERE o.staff_id = s.id AND ${SOLD} AND o.created_at >= ? AND o.created_at < ?) AS manualDiscountValue
    FROM staff s WHERE s.role IN ('cashier', 'manager') ORDER BY sales DESC, s.name`,
  r.start, r.end, r.start, r.end, r.start, r.end, r.start, r.end, r.start, r.end, r.start, r.end)
    .filter((s) => s.orders || s.cancels || s.refunds)
    .map(({ id, ...rest }) => rest);
  return { rows, csv: rows };
}

function kitchen(r) {
  const s = db.settingsObject();
  const done = db.all(`SELECT o.number, o.paid_at, o.ready_at, ${LOCAL_HOUR} AS hour FROM orders o
                       WHERE o.ready_at IS NOT NULL AND o.paid_at IS NOT NULL AND o.created_at >= ? AND o.created_at < ?
                       ORDER BY o.created_at`, r.start, r.end)
    .map((o) => ({ ...o, prep: Math.max(0, Math.round((o.ready_at - o.paid_at) / 1000)) }));
  const secs = done.map((o) => o.prep).sort((a, b) => a - b);
  const lateLimit = s.lateMinutes * 60;
  const p90 = secs.length ? secs[Math.min(secs.length - 1, Math.ceil(secs.length * 0.9) - 1)] : 0;
  const byHour = [];
  for (let h = 0; h < 24; h++) {
    const inHour = done.filter((o) => o.hour === h);
    if (!inHour.length) continue;
    byHour.push({
      hour: h,
      orders: inHour.length,
      averagePrepSeconds: Math.round(inHour.reduce((t, o) => t + o.prep, 0) / inHour.length),
      late: inHour.filter((o) => o.prep > lateLimit).length,
    });
  }
  return {
    lateMinutes: s.lateMinutes,
    orders: done.length,
    averagePrepSeconds: secs.length ? Math.round(secs.reduce((a, b) => a + b, 0) / secs.length) : 0,
    p90PrepSeconds: p90,
    late: done.filter((o) => o.prep > lateLimit).map((o) => ({ number: o.number, prepSeconds: o.prep, readyAt: o.ready_at })),
    byHour,
    csv: byHour,
  };
}

function shifts(r) {
  const rows = db.all('SELECT * FROM shifts WHERE opened_at >= ? AND opened_at < ? ORDER BY opened_at', r.start, r.end)
    .map((s) => orders.shiftSummary(s));
  const csv = rows.map((s) => ({
    shift: s.id, till: s.device, openedBy: s.openedBy, openedAt: new Date(s.openedAt).toISOString(),
    closedBy: s.closedBy || '', closedAt: s.closedAt ? new Date(s.closedAt).toISOString() : '',
    openingFloat: s.openingFloat, cashSales: s.cashSales, cashRefunds: s.cashRefunds, cashIn: s.cashIn, cashOut: s.cashOut,
    expectedCash: s.expectedCash, countedCash: s.countedCash ?? '', difference: s.difference ?? '',
  }));
  return { rows, csv };
}

const REPORTS = { sales, products, payments, promotions, staff, kitchen, shifts };

function report(name, query) {
  const fn = REPORTS[name];
  if (!fn) throw httpError(404, 'NO_REPORT', 'Unknown report.');
  const r = range(query);
  return { name, from: r.from, to: r.to, ...fn(r) };
}

function toCsv(rows) {
  if (!rows || !rows.length) return 'no rows\n';
  const keys = Object.keys(rows[0]);
  const cell = (v) => {
    const s = v == null ? '' : String(v);
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  return [keys.join(','), ...rows.map((row) => keys.map((k) => cell(row[k])).join(','))].join('\n') + '\n';
}

// ---------------------------------------------------------------- overview (what needs attention now)
function overview() {
  const now = Date.now();
  const s = db.settingsObject();
  const open = orders.loadOrders(`o.status IN ('AWAITING_PAYMENT','PREPARING','READY')`);
  const late = open
    .filter((o) => o.status === 'PREPARING' && now - (o.paidAt || o.createdAt) > s.lateMinutes * 60_000)
    .map((o) => ({ id: o.id, number: o.number, minutes: Math.floor((now - (o.paidAt || o.createdAt)) / 60_000), items: o.lines.reduce((t, l) => t + l.qty, 0) }));
  const awaiting = open.filter((o) => o.status === 'AWAITING_PAYMENT')
    .map((o) => ({ id: o.id, number: o.number, total: o.total, createdAt: o.createdAt, minutes: Math.floor((now - o.createdAt) / 60_000) }));
  const openShifts = db.all('SELECT * FROM shifts WHERE closed_at IS NULL ORDER BY opened_at').map((x) => orders.shiftSummary(x));
  const start = orders.startOfToday();
  const t = db.one(`SELECT COUNT(*) AS orders, COALESCE(SUM(o.total - o.refunded), 0) AS net
                    FROM orders o WHERE ${SOLD} AND o.created_at >= ?`, start);
  const cancelled = db.one("SELECT COUNT(*) AS n FROM orders WHERE status = 'CANCELLED' AND cancelled_at >= ?", start).n;
  const refunds = db.one("SELECT COALESCE(SUM(amount), 0) AS v FROM payments WHERE kind = 'REFUND' AND at >= ?", start).v;
  const devices = db.all('SELECT id, name, role, last_seen FROM devices WHERE revoked = 0 ORDER BY role, name')
    .map((d) => ({ id: d.id, name: d.name, role: d.role, lastSeen: d.last_seen, online: d.last_seen != null && now - d.last_seen < 90_000 }));
  return {
    now,
    settings: s,
    counts: {
      awaitingPayment: awaiting.length,
      preparing: open.filter((o) => o.status === 'PREPARING').length,
      ready: open.filter((o) => o.status === 'READY').length,
    },
    late,
    awaiting,
    openShifts,
    today: { orders: t.orders, net: t.net, averageOrder: t.orders ? Math.round(t.net / t.orders) : 0, cancelled, refunds },
    devices,
  };
}

module.exports = { report, toCsv, overview, range };
