'use strict';

const db = require('./db');
const auth = require('./auth');
const { httpError } = require('./http');
const { priceCart, campaignActive, campaignValue, describeCampaign } = require('./pricing');

const METHODS = ['Cash', 'Card', 'QRIS', 'E-Wallet'];
const KIOSK_METHODS = ['Card', 'QRIS'];
const ORDER_TYPES = ['Eat In', 'Take Away'];
const OPEN_STATUSES = ['AWAITING_PAYMENT', 'PREPARING', 'READY'];
const BOARD_READY_MS = 10 * 60 * 1000;

function startOfToday(now = new Date()) {
  const d = new Date(now);
  d.setHours(0, 0, 0, 0);
  return d.getTime();
}

// ---------------------------------------------------------------- catalog + pricing inputs
function loadProducts() {
  const byGroup = new Map();
  for (const o of db.all('SELECT * FROM options ORDER BY group_id, sort, id')) {
    if (!byGroup.has(o.group_id)) byGroup.set(o.group_id, new Map());
    byGroup.get(o.group_id).set(o.id, o);
  }
  const map = new Map();
  for (const p of db.all('SELECT p.*, c.active AS category_active FROM products p JOIN categories c ON c.id = p.category_id')) {
    map.set(p.id, {
      ...p,
      active: Boolean(p.active && p.category_active),
      options: p.option_group_id ? byGroup.get(p.option_group_id) || new Map() : new Map(),
    });
  }
  return map;
}

function loadCampaigns() {
  const campaigns = db.all('SELECT * FROM campaigns WHERE active = 1');
  const targets = db.all('SELECT * FROM campaign_targets');
  for (const c of campaigns) c.targets = targets.filter((t) => t.campaign_id === c.id);
  return campaigns;
}

function findVoucher(code) {
  const c = String(code || '').trim().toUpperCase();
  return c ? db.one('SELECT * FROM vouchers WHERE code = ?', c) || null : null;
}

function quote(body, now = new Date()) {
  return priceCart({
    cart: Array.isArray(body.lines) ? body.lines : [],
    products: loadProducts(),
    campaigns: loadCampaigns(),
    voucher: findVoucher(body.voucherCode),
    voucherCode: body.voucherCode,
    manual: body.manual,
    settings: db.settingsObject(),
    now,
  });
}

/** Changes when the menu is edited or when a campaign starts or ends, so devices refetch prices. */
function catalogVersion(now = new Date()) {
  const live = loadCampaigns().filter((c) => campaignActive(c, now)).map((c) => c.id).sort((a, b) => a - b);
  return `${db.setting('catalog_version')}-${live.join('.')}`;
}

function catalog(now = new Date()) {
  const live = loadCampaigns().filter((c) => campaignActive(c, now));
  const optionRows = db.all('SELECT id, group_id, label, extra FROM options ORDER BY sort, id');
  const optionGroups = db.all('SELECT id, name FROM option_groups ORDER BY id').map((g) => ({
    id: g.id,
    name: g.name,
    options: optionRows.filter((o) => o.group_id === g.id).map((o) => ({ id: o.id, label: o.label, extra: o.extra })),
  }));
  const products = db.all(`SELECT p.* FROM products p JOIN categories c ON c.id = p.category_id
                           WHERE p.active = 1 AND c.active = 1 ORDER BY p.sort, p.id`).map((p) => {
    // Shown on menu tiles. The cart quote is still the source of truth.
    let promoPrice = null;
    let promoLabel = null;
    let bestValue = 0;
    for (const c of live) {
      const hit = c.targets.some((t) => t.product_id === p.id || t.category_id === p.category_id);
      if (!hit) continue;
      if (c.type === 'BXGY') {
        if (!promoLabel) promoLabel = describeCampaign(c);
        continue;
      }
      const v = campaignValue(c, p.price, 1);
      if (v > bestValue) {
        bestValue = v;
        promoPrice = p.price - v;
        promoLabel = describeCampaign(c);
      }
    }
    return {
      id: p.id,
      categoryId: p.category_id,
      name: p.name,
      description: p.description,
      price: p.price,
      picture: p.picture,
      popular: Boolean(p.popular),
      optionGroupId: p.option_group_id,
      promoPrice,
      promoLabel,
    };
  });
  return {
    version: catalogVersion(now),
    settings: db.settingsObject(),
    categories: db.all('SELECT id, name FROM categories WHERE active = 1 ORDER BY sort, id'),
    optionGroups,
    products,
    campaigns: live.map((c) => ({ id: c.id, name: c.name, banner: c.banner || c.name, description: describeCampaign(c) })),
  };
}

// ---------------------------------------------------------------- order objects
function loadOrders(where, params = [], order = 'o.created_at') {
  const rows = db.all(`SELECT o.*, s.name AS staff_name, d.name AS device_name
                       FROM orders o LEFT JOIN staff s ON s.id = o.staff_id LEFT JOIN devices d ON d.id = o.device_id
                       WHERE ${where} ORDER BY ${order}`, ...params);
  if (!rows.length) return [];
  const ids = rows.map((r) => r.id);
  const marks = ids.map(() => '?').join(',');
  const lines = db.all(`SELECT * FROM order_lines WHERE order_id IN (${marks}) ORDER BY id`, ...ids);
  const pays = db.all(`SELECT * FROM payments WHERE order_id IN (${marks}) ORDER BY id`, ...ids);
  const linesBy = new Map();
  const paysBy = new Map();
  for (const l of lines) (linesBy.get(l.order_id) || linesBy.set(l.order_id, []).get(l.order_id)).push(l);
  for (const p of pays) (paysBy.get(p.order_id) || paysBy.set(p.order_id, []).get(p.order_id)).push(p);
  return rows.map((o) => ({
    id: o.id,
    number: o.number,
    source: o.source,
    orderType: o.order_type,
    status: o.status,
    createdAt: o.created_at,
    paidAt: o.paid_at,
    readyAt: o.ready_at,
    collectedAt: o.collected_at,
    cancelledAt: o.cancelled_at,
    paid: o.paid_at != null,
    staffName: o.staff_name,
    deviceName: o.device_name,
    subtotal: o.subtotal,
    campaignDiscount: o.campaign_discount,
    voucherCode: o.voucher_code,
    voucherDiscount: o.voucher_discount,
    manualDiscount: o.manual_discount,
    manualReason: o.manual_reason,
    tax: o.tax,
    total: o.total,
    refunded: o.refunded,
    cancelReason: o.cancel_reason,
    lines: (linesBy.get(o.id) || []).map((l) => ({
      id: l.id,
      productId: l.product_id,
      optionId: l.option_id,
      name: l.name,
      option: l.option_label,
      picture: l.picture,
      unitPrice: l.unit_price,
      qty: l.qty,
      lineDiscount: l.line_discount,
      campaignName: l.campaign_name,
      refundedQty: l.refunded_qty,
    })),
    payments: (paysBy.get(o.id) || []).map((p) => ({
      id: p.id,
      method: p.method,
      kind: p.kind,
      amount: p.amount,
      tendered: p.tendered,
      change: p.change_due,
      ref: p.ref,
      reason: p.reason,
      at: p.at,
    })),
  }));
}

function orderById(id) {
  const o = loadOrders('o.id = ?', [Number(id)])[0];
  if (!o) throw httpError(404, 'NOT_FOUND', 'Order not found.');
  return o;
}

function nextNumber() {
  const current = Number(db.setting('order_counter'));
  const next = current >= 999 || current < 100 ? 101 : current + 1;
  db.setSetting('order_counter', next);
  return String(next);
}

// ---------------------------------------------------------------- guards
function requireCashier(device, staff) {
  if (device.role !== 'cashier' || !staff) throw httpError(403, 'CASHIER_ONLY', 'Sign in on a cashier device first.');
}

function currentShift(deviceId) {
  return db.one('SELECT * FROM shifts WHERE device_id = ? AND closed_at IS NULL', deviceId) || null;
}

function requireOpenShift(deviceId) {
  const s = currentShift(deviceId);
  if (!s) throw httpError(409, 'NO_SHIFT', 'Open a shift before taking payments.');
  return s;
}

function approve(staff, pin, deviceId) {
  if (staff && staff.role === 'manager') return staff;
  return auth.requireManagerPin(pin, deviceId);
}

function checkPayments(list, total) {
  let sum = 0;
  const out = list.map((p) => {
    if (!METHODS.includes(p.method)) throw httpError(400, 'BAD_METHOD', `Unknown payment method: ${p.method}`);
    const amount = Math.round(Number(p.amount));
    if (!(amount > 0)) throw httpError(400, 'BAD_AMOUNT', 'Payment amounts must be positive.');
    let tendered = null;
    let change = null;
    if (p.method === 'Cash') {
      tendered = p.tendered == null ? amount : Math.round(Number(p.tendered));
      if (!(tendered >= amount)) throw httpError(400, 'BAD_TENDERED', 'Cash received is less than the cash amount.');
      change = tendered - amount;
    }
    sum += amount;
    return { method: p.method, amount, tendered, change, ref: p.ref ? String(p.ref).slice(0, 64) : null };
  });
  if (sum !== total) {
    throw httpError(409, 'AMOUNT_MISMATCH', `Payments add up to ${sum} but the order total is ${total}.`, { total });
  }
  return out;
}

function insertPayments(orderId, list, shiftId, staffId, at, kind = 'PAYMENT', reason = null) {
  const stmt = db.get().prepare(`INSERT INTO payments(order_id, shift_id, method, kind, amount, tendered, change_due, ref, reason, staff_id, at)
                                 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`);
  for (const p of list) {
    stmt.run(orderId, shiftId, p.method, kind, p.amount, p.tendered ?? null, p.change ?? null, p.ref ?? null, reason, staffId, at);
  }
}

function useVoucher(voucherId, delta) {
  if (!voucherId) return;
  if (delta > 0) {
    const v = db.one('SELECT max_uses, used_count FROM vouchers WHERE id = ?', voucherId);
    if (v && v.max_uses != null && v.used_count >= v.max_uses) {
      throw httpError(409, 'VOUCHER_INVALID', 'This voucher has been fully used.');
    }
  }
  db.run('UPDATE vouchers SET used_count = MAX(0, used_count + ?) WHERE id = ?', delta, voucherId);
}

// ---------------------------------------------------------------- create / pay
function createOrder({ device, staff, body }) {
  const requestId = body.requestId ? String(body.requestId).slice(0, 64) : null;
  if (requestId) {
    const seen = db.one('SELECT id FROM orders WHERE request_id = ?', requestId);
    if (seen) return orderById(seen.id);
  }
  if (!ORDER_TYPES.includes(body.orderType)) throw httpError(400, 'BAD_TYPE', 'Choose eat in or take away.');
  if (!Array.isArray(body.lines) || !body.lines.length) throw httpError(400, 'EMPTY', 'The order has no items.');

  const isKiosk = device.role === 'kiosk';
  if (!isKiosk) requireCashier(device, staff);
  if (isKiosk && body.manual) throw httpError(403, 'FORBIDDEN', 'The kiosk cannot apply manual discounts.');

  const q = quote(body);
  if (q.errors.length) throw httpError(400, 'BAD_CART', q.errors.join(' '), { quote: q });
  if (body.voucherCode && !q.manual && !q.voucher.applied) {
    throw httpError(409, 'VOUCHER_INVALID', q.voucher.message, { quote: q });
  }
  const approver = q.manual && q.manual.needsApproval ? approve(staff, body.approvalPin, device.id) : null;

  const payments = Array.isArray(body.payments) ? body.payments : [];
  let shift = null;
  if (isKiosk) {
    if (body.payLater ? payments.length : payments.length !== 1 || !KIOSK_METHODS.includes(payments[0].method)) {
      throw httpError(400, 'BAD_PAYMENT', 'Kiosk orders are paid by card or QRIS, or at the counter.');
    }
  } else {
    if (!payments.length) throw httpError(400, 'BAD_PAYMENT', 'Take payment before sending the order.');
    shift = requireOpenShift(device.id);
  }

  let normalized = [];
  try {
    normalized = payments.length ? checkPayments(payments, q.total) : [];
  } catch (e) {
    if (e.code === 'AMOUNT_MISMATCH') e.extra = { ...e.extra, quote: q };
    throw e;
  }

  const id = db.tx(() => {
    const now = Date.now();
    const paid = normalized.length > 0;
    const res = db.run(`INSERT INTO orders(request_id, number, source, order_type, status, created_at, paid_at, staff_id, device_id,
                          shift_id, subtotal, campaign_discount, voucher_id, voucher_code, voucher_discount, manual_discount,
                          manual_reason, manual_approved_by, tax, total)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      requestId, nextNumber(), isKiosk ? 'KIOSK' : 'COUNTER', body.orderType, paid ? 'PREPARING' : 'AWAITING_PAYMENT',
      now, paid ? now : null, staff ? staff.id : null, device.id, shift ? shift.id : null,
      q.subtotal, q.campaignDiscount, q.voucher.applied ? q.voucher.id : null, q.voucher.applied ? q.voucher.code : null,
      q.voucher.discount, q.manual ? q.manual.discount : 0, q.manual ? q.manual.reason : null,
      approver ? approver.id : null, q.tax, q.total);
    const orderId = Number(res.lastInsertRowid);
    const line = db.get().prepare(`INSERT INTO order_lines(order_id, product_id, option_id, category_id, name, option_label, picture,
                                     unit_price, qty, line_discount, campaign_id, campaign_name)
                                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`);
    for (const l of q.lines) {
      line.run(orderId, l.productId, l.optionId, l.categoryId, l.name, l.optionLabel, l.picture, l.unitPrice, l.qty,
        l.lineDiscount, l.campaignId, l.campaignName);
    }
    insertPayments(orderId, normalized, shift ? shift.id : null, staff ? staff.id : null, now);
    if (paid && q.voucher.applied) useVoucher(q.voucher.id, 1);
    db.bump('sync_version');
    return orderId;
  });
  return orderById(id);
}

/** Cashier collects payment for a kiosk "pay at counter" order. */
function payOrder({ device, staff, id, body }) {
  requireCashier(device, staff);
  const o = db.one('SELECT * FROM orders WHERE id = ?', Number(id));
  if (!o) throw httpError(404, 'NOT_FOUND', 'Order not found.');
  if (o.status !== 'AWAITING_PAYMENT') throw httpError(409, 'ALREADY_PAID', `Order ${o.number} is already paid or closed.`);
  const shift = requireOpenShift(device.id);
  const list = checkPayments(Array.isArray(body.payments) ? body.payments : [], o.total);
  db.tx(() => {
    const now = Date.now();
    insertPayments(o.id, list, shift.id, staff.id, now);
    db.run(`UPDATE orders SET status = 'PREPARING', paid_at = ?, shift_id = ?, staff_id = COALESCE(staff_id, ?) WHERE id = ?`,
      now, shift.id, staff.id, o.id);
    useVoucher(o.voucher_id, 1);
    db.bump('sync_version');
  });
  return orderById(o.id);
}

// ---------------------------------------------------------------- status changes
const TRANSITIONS = {
  kitchen: { PREPARING: ['READY'], READY: ['PREPARING'] },
  cashier: { READY: ['COLLECTED'] },
};

function setStatus({ device, staff, id, status }) {
  if (!staff) throw httpError(403, 'SIGN_IN', 'Sign in first.');
  const o = db.one('SELECT id, number, status FROM orders WHERE id = ?', Number(id));
  if (!o) throw httpError(404, 'NOT_FOUND', 'Order not found.');
  const allowed = (TRANSITIONS[device.role] || {})[o.status] || [];
  if (!allowed.includes(status)) {
    throw httpError(409, 'BAD_STATUS', `Order ${o.number} cannot go from ${o.status.toLowerCase()} to ${String(status).toLowerCase()} here.`);
  }
  db.tx(() => {
    const now = Date.now();
    if (status === 'READY') db.run("UPDATE orders SET status = 'READY', ready_at = ? WHERE id = ?", now, o.id);
    if (status === 'PREPARING') db.run("UPDATE orders SET status = 'PREPARING', ready_at = NULL WHERE id = ?", o.id);
    if (status === 'COLLECTED') db.run("UPDATE orders SET status = 'COLLECTED', collected_at = ? WHERE id = ?", now, o.id);
    db.bump('sync_version');
  });
  return orderById(o.id);
}

// ---------------------------------------------------------------- cancel / refund
function netByMethod(orderId) {
  const rows = db.all(`SELECT method, SUM(CASE WHEN kind = 'PAYMENT' THEN amount ELSE -amount END) AS net
                       FROM payments WHERE order_id = ? GROUP BY method`, orderId);
  return rows.filter((r) => r.net > 0);
}

function cancelOrder({ device, staff, id, body }) {
  requireCashier(device, staff);
  const o = db.one('SELECT * FROM orders WHERE id = ?', Number(id));
  if (!o) throw httpError(404, 'NOT_FOUND', 'Order not found.');
  if (o.status === 'CANCELLED') throw httpError(409, 'ALREADY_CANCELLED', `Order ${o.number} is already cancelled.`);
  const reason = String(body.reason || '').trim();
  if (!reason) throw httpError(400, 'REASON', 'Give a reason for cancelling.');

  const paid = o.paid_at != null;
  const approver = paid ? approve(staff, body.approvalPin, device.id) : null;
  const refunds = paid ? netByMethod(o.id) : [];
  const shift = currentShift(device.id);
  if (refunds.some((r) => r.method === 'Cash') && !shift) {
    throw httpError(409, 'NO_SHIFT', 'Open a shift first: this cancel gives cash back from the drawer.');
  }
  db.tx(() => {
    const now = Date.now();
    insertPayments(o.id, refunds.map((r) => ({ method: r.method, amount: r.net })), shift ? shift.id : null, staff.id, now, 'REFUND', reason);
    const refundTotal = refunds.reduce((s, r) => s + r.net, 0);
    db.run(`UPDATE orders SET status = 'CANCELLED', cancelled_at = ?, cancelled_by = ?, cancel_reason = ?, refunded = refunded + ?
            WHERE id = ?`, now, (approver || staff).id, reason, refundTotal, o.id);
    if (paid) useVoucher(o.voucher_id, -1);
    db.bump('sync_version');
  });
  return orderById(o.id);
}

function refundAmount(o, lines, picks) {
  const afterCampaign = o.subtotal - o.campaign_discount;
  const orderDiscount = o.voucher_discount + o.manual_discount;
  const taxable = afterCampaign - orderDiscount;
  const ratio = afterCampaign > 0 ? taxable / afterCampaign : 0;
  const taxRatio = taxable > 0 ? o.tax / taxable : 0;
  let net = 0;
  for (const { line, qty } of picks) {
    net += qty * ((line.unit_price * line.qty - line.line_discount) / line.qty);
  }
  return Math.min(Math.round(net * ratio * (1 + taxRatio)), o.total - o.refunded);
}

function refundItems({ device, staff, id, body }) {
  requireCashier(device, staff);
  const o = db.one('SELECT * FROM orders WHERE id = ?', Number(id));
  if (!o) throw httpError(404, 'NOT_FOUND', 'Order not found.');
  if (o.paid_at == null || o.status === 'CANCELLED') throw httpError(409, 'NOT_REFUNDABLE', `Order ${o.number} has nothing to refund.`);
  const reason = String(body.reason || '').trim();
  if (!reason) throw httpError(400, 'REASON', 'Give a reason for the refund.');

  const lines = db.all('SELECT * FROM order_lines WHERE order_id = ?', o.id);
  const picks = [];
  for (const req of Array.isArray(body.lines) ? body.lines : []) {
    const line = lines.find((l) => l.id === Number(req.lineId));
    const qty = Number(req.qty);
    if (!line || !Number.isInteger(qty) || qty < 1) continue;
    if (qty > line.qty - line.refunded_qty) {
      throw httpError(400, 'TOO_MANY', `Only ${line.qty - line.refunded_qty} × ${line.name} can still be refunded.`);
    }
    picks.push({ line, qty });
  }
  if (!picks.length) throw httpError(400, 'NOTHING', 'Choose at least one item to refund.');

  const paidMethods = netByMethod(o.id).map((r) => r.method);
  if (!paidMethods.includes(body.method)) {
    throw httpError(400, 'BAD_METHOD', `Refund to one of the methods used: ${paidMethods.join(', ') || 'none left'}.`);
  }
  const approver = approve(staff, body.approvalPin, device.id);
  const shift = currentShift(device.id);
  if (body.method === 'Cash' && !shift) throw httpError(409, 'NO_SHIFT', 'Open a shift first: cash refunds come from the drawer.');
  const amount = refundAmount(o, lines, picks);
  if (!(amount > 0)) throw httpError(409, 'NOTHING_LEFT', 'Nothing left to refund on this order.');

  db.tx(() => {
    const now = Date.now();
    for (const { line, qty } of picks) {
      db.run('UPDATE order_lines SET refunded_qty = refunded_qty + ? WHERE id = ?', qty, line.id);
    }
    insertPayments(o.id, [{ method: body.method, amount }], shift ? shift.id : null, staff.id, now, 'REFUND',
      `${reason} (approved by ${approver.name})`);
    db.run('UPDATE orders SET refunded = refunded + ? WHERE id = ?', amount, o.id);
    db.bump('sync_version');
  });
  return { amount, order: orderById(o.id) };
}

// ---------------------------------------------------------------- held orders
function listHeld() {
  return db.all(`SELECT h.id, h.label, h.cart, h.created_at, s.name AS staff_name
                 FROM held_orders h LEFT JOIN staff s ON s.id = h.staff_id ORDER BY h.created_at`)
    .map((h) => ({ id: h.id, label: h.label, cart: JSON.parse(h.cart), createdAt: h.created_at, staffName: h.staff_name }));
}

function holdOrder({ device, staff, body }) {
  requireCashier(device, staff);
  const cart = body.cart || {};
  if (!Array.isArray(cart.lines) || !cart.lines.length) throw httpError(400, 'EMPTY', 'There is nothing to hold.');
  const clean = {
    orderType: ORDER_TYPES.includes(cart.orderType) ? cart.orderType : 'Eat In',
    voucherCode: cart.voucherCode ? String(cart.voucherCode).slice(0, 32) : null,
    lines: cart.lines.slice(0, 100).map((l) => ({
      productId: Number(l.productId),
      optionId: l.optionId == null ? null : Number(l.optionId),
      qty: Math.max(1, Math.min(99, Number(l.qty) || 1)),
    })),
  };
  const label = String(body.label || '').trim().slice(0, 40) || `Held at ${new Date().toTimeString().slice(0, 5)}`;
  db.run('INSERT INTO held_orders(label, cart, staff_id, device_id, created_at) VALUES (?, ?, ?, ?, ?)',
    label, JSON.stringify(clean), staff.id, device.id, Date.now());
  return listHeld();
}

function recallHeld({ device, staff, id }) {
  requireCashier(device, staff);
  const h = db.one('SELECT * FROM held_orders WHERE id = ?', Number(id));
  if (!h) throw httpError(404, 'NOT_FOUND', 'That held order was already recalled.');
  db.run('DELETE FROM held_orders WHERE id = ?', h.id);
  return { id: h.id, label: h.label, cart: JSON.parse(h.cart) };
}

// ---------------------------------------------------------------- shifts
function shiftSummary(shift) {
  if (!shift) return null;
  const pay = db.all('SELECT method, kind, SUM(amount) AS total FROM payments WHERE shift_id = ? GROUP BY method, kind', shift.id);
  const sumPay = (m, k) => (pay.find((r) => r.method === m && r.kind === k) || {}).total || 0;
  const movements = db.all(`SELECT c.id, c.type, c.amount, c.reason, c.at, s.name AS staff_name
                            FROM cash_movements c JOIN staff s ON s.id = c.staff_id WHERE c.shift_id = ? ORDER BY c.at`, shift.id);
  const cashIn = movements.filter((m) => m.type === 'IN').reduce((s, m) => s + m.amount, 0);
  const cashOut = movements.filter((m) => m.type === 'OUT').reduce((s, m) => s + m.amount, 0);
  const cashSales = sumPay('Cash', 'PAYMENT');
  const cashRefunds = sumPay('Cash', 'REFUND');
  const expected = shift.opening_float + cashSales - cashRefunds + cashIn - cashOut;
  const names = db.one(`SELECT o.name AS opened_by, c.name AS closed_by, d.name AS device
                        FROM shifts x JOIN staff o ON o.id = x.opened_by LEFT JOIN staff c ON c.id = x.closed_by
                        JOIN devices d ON d.id = x.device_id WHERE x.id = ?`, shift.id);
  return {
    id: shift.id,
    device: names.device,
    openedBy: names.opened_by,
    openedAt: shift.opened_at,
    closedBy: names.closed_by,
    closedAt: shift.closed_at,
    openingFloat: shift.opening_float,
    cashSales,
    cashRefunds,
    cashIn,
    cashOut,
    expectedCash: shift.closed_at ? shift.expected_cash : expected,
    countedCash: shift.counted_cash,
    difference: shift.closed_at ? shift.counted_cash - shift.expected_cash : null,
    note: shift.note,
    orders: db.one('SELECT COUNT(*) AS n FROM orders WHERE shift_id = ?', shift.id).n,
    byMethod: METHODS.map((m) => ({ method: m, payments: sumPay(m, 'PAYMENT'), refunds: sumPay(m, 'REFUND') })),
    movements: movements.map((m) => ({ id: m.id, type: m.type, amount: m.amount, reason: m.reason, at: m.at, staffName: m.staff_name })),
  };
}

function shiftState({ device, staff }) {
  requireCashier(device, staff);
  return { shift: shiftSummary(currentShift(device.id)) };
}

function openShift({ device, staff, body }) {
  requireCashier(device, staff);
  if (currentShift(device.id)) throw httpError(409, 'SHIFT_OPEN', 'A shift is already open on this till.');
  const float = Math.round(Number(body.openingFloat));
  if (!Number.isFinite(float) || float < 0) throw httpError(400, 'BAD_FLOAT', 'Enter the starting cash in the drawer.');
  const id = Number(db.run('INSERT INTO shifts(device_id, opened_by, opened_at, opening_float) VALUES (?, ?, ?, ?)',
    device.id, staff.id, Date.now(), float).lastInsertRowid);
  return { shift: shiftSummary(db.one('SELECT * FROM shifts WHERE id = ?', id)) };
}

function cashMovement({ device, staff, body }) {
  requireCashier(device, staff);
  const shift = requireOpenShift(device.id);
  const type = body.type === 'OUT' ? 'OUT' : body.type === 'IN' ? 'IN' : null;
  const amount = Math.round(Number(body.amount));
  const reason = String(body.reason || '').trim();
  if (!type) throw httpError(400, 'BAD_TYPE', 'Choose cash in or cash out.');
  if (!(amount > 0)) throw httpError(400, 'BAD_AMOUNT', 'Enter an amount above zero.');
  if (!reason) throw httpError(400, 'REASON', 'Give a reason.');
  db.run('INSERT INTO cash_movements(shift_id, type, amount, reason, staff_id, at) VALUES (?, ?, ?, ?, ?, ?)',
    shift.id, type, amount, reason.slice(0, 120), staff.id, Date.now());
  return { shift: shiftSummary(shift) };
}

function closeShift({ device, staff, body }) {
  requireCashier(device, staff);
  const shift = requireOpenShift(device.id);
  const counted = Math.round(Number(body.countedCash));
  if (!Number.isFinite(counted) || counted < 0) throw httpError(400, 'BAD_COUNT', 'Enter the cash you counted.');
  const expected = shiftSummary(shift).expectedCash;
  db.run('UPDATE shifts SET closed_by = ?, closed_at = ?, counted_cash = ?, expected_cash = ?, note = ? WHERE id = ?',
    staff.id, Date.now(), counted, expected, String(body.note || '').slice(0, 200) || null, shift.id);
  return { shift: shiftSummary(db.one('SELECT * FROM shifts WHERE id = ?', shift.id)) };
}

// ---------------------------------------------------------------- sync, board, attempts
function sync(since) {
  const version = Number(db.setting('sync_version'));
  const base = { version, catalogVersion: catalogVersion(), serverTime: Date.now() };
  if (since != null && Number(since) === version) return { ...base, unchanged: true };
  const orders = loadOrders(`o.created_at >= ? OR o.status IN ('AWAITING_PAYMENT','PREPARING','READY')`, [startOfToday()]);
  return { ...base, orders };
}

function board() {
  const now = Date.now();
  const rows = db.all(`SELECT number, status, paid_at, ready_at FROM orders
                       WHERE status = 'PREPARING' OR (status = 'READY' AND ready_at > ?)
                       ORDER BY COALESCE(ready_at, paid_at, created_at)`, now - BOARD_READY_MS);
  return {
    storeName: db.setting('store_name'),
    serverTime: now,
    preparing: rows.filter((r) => r.status === 'PREPARING').map((r) => r.number),
    ready: rows.filter((r) => r.status === 'READY').map((r) => ({ number: r.number, readyAt: r.ready_at })),
  };
}

function recordAttempt({ device, body }) {
  const outcome = ['DECLINED', 'CANCELLED', 'TIMEOUT'].includes(body.outcome) ? body.outcome : null;
  if (!outcome || !METHODS.includes(body.method)) throw httpError(400, 'BAD_ATTEMPT', 'Unknown payment attempt.');
  db.run('INSERT INTO payment_attempts(device_id, method, amount, outcome, reason, at) VALUES (?, ?, ?, ?, ?, ?)',
    device.id, body.method, Math.round(Number(body.amount)) || 0, outcome, String(body.reason || '').slice(0, 120) || null, Date.now());
  return { ok: true };
}

module.exports = {
  METHODS, OPEN_STATUSES, startOfToday, quote, catalog, catalogVersion, loadOrders, orderById,
  createOrder, payOrder, setStatus, cancelOrder, refundItems, refundAmount,
  listHeld, holdOrder, recallHeld, shiftSummary, currentShift, shiftState, openShift, cashMovement, closeShift,
  sync, board, recordAttempt,
};
