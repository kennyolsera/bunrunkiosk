'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const db = require('../src/db');
const seed = require('../src/seed');
const { createServer } = require('../server');

db.open(':memory:');
const creds = seed.seedIfEmpty();
const server = createServer();
let base;
let cookie = '';

async function call(method, path, { body, token, staff, admin } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  if (staff) headers['X-Staff-Token'] = staff;
  if (admin) headers.Cookie = cookie;
  const res = await fetch(base + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const setCookie = res.headers.get('set-cookie');
  if (setCookie) cookie = setCookie.split(';')[0];
  const type = res.headers.get('content-type') || '';
  return { status: res.status, body: type.includes('json') ? await res.json() : await res.text() };
}

const ok = async (p) => {
  const r = await p;
  assert.equal(r.status, 200, JSON.stringify(r.body));
  return r.body;
};

test.before(() => new Promise((resolve) => server.listen(0, () => {
  base = `http://127.0.0.1:${server.address().port}`;
  resolve();
})));
test.after(() => server.close());

const s = {}; // shared state across the ordered steps below

test('admin signs in and pairs a kiosk, a cashier and a kitchen screen', async () => {
  assert.equal((await call('POST', '/admin/api/login', { body: { email: creds.email, password: 'wrong' } })).status, 401);
  await ok(call('POST', '/admin/api/login', { body: { email: creds.email, password: creds.password } }));
  assert.ok(cookie.startsWith('bo='));
  for (const role of ['kiosk', 'cashier', 'kitchen']) {
    const code = await ok(call('POST', '/admin/api/pairing-codes', { body: { role, name: `Test ${role}` }, admin: true }));
    const paired = await ok(call('POST', '/api/devices/pair', { body: { code: code.code } }));
    assert.equal(paired.device.role, role);
    s[role] = paired.token;
  }
  assert.equal((await call('POST', '/api/devices/pair', { body: { code: '000000' } })).status, 400);
  assert.equal((await call('GET', '/api/catalog')).status, 401);
});

test('admin writes must be JSON', async () => {
  const res = await fetch(base + '/admin/api/categories', { method: 'POST', headers: { Cookie: cookie, 'Content-Type': 'application/x-www-form-urlencoded' }, body: 'name=x' });
  assert.equal(res.status, 415);
});

test('kiosk: catalog, quote with voucher, card order', async () => {
  const cat = await ok(call('GET', '/api/catalog', { token: s.kiosk }));
  assert.ok(cat.products.length > 20);
  const burger = cat.products.find((p) => p.name === 'Classic Cheeseburger');
  const meal = cat.optionGroups.find((g) => g.id === burger.optionGroupId).options[1];
  s.burger = burger;
  s.meal = meal;
  const lines = [{ productId: burger.id, optionId: meal.id, qty: 2 }];
  const q = await ok(call('POST', '/api/quote', { token: s.kiosk, body: { lines, voucherCode: 'welcome10' } }));
  assert.equal(q.subtotal, 90000);
  assert.equal(q.voucher.applied, true);
  assert.equal(q.total, 81000 + 8100);
  assert.equal((await call('POST', '/api/quote', { token: s.kiosk, body: { lines, manual: { type: 'PCT', value: 5, reason: 'x' } } })).status, 403);

  const wrong = await call('POST', '/api/orders', { token: s.kiosk, body: { orderType: 'Eat In', lines, voucherCode: 'WELCOME10', payments: [{ method: 'Card', amount: 1000, ref: 'X' }] } });
  assert.equal(wrong.status, 409);
  assert.equal(wrong.body.quote.total, 89100);

  const o = await ok(call('POST', '/api/orders', { token: s.kiosk, body: { requestId: 'k-1', orderType: 'Eat In', lines, voucherCode: 'WELCOME10', payments: [{ method: 'Card', amount: 89100, ref: 'CRD-1' }] } }));
  assert.equal(o.status, 'PREPARING');
  assert.equal(o.number, '101');
  s.cardOrder = o;
  const again = await ok(call('POST', '/api/orders', { token: s.kiosk, body: { requestId: 'k-1', orderType: 'Eat In', lines, payments: [{ method: 'Card', amount: 89100 }] } }));
  assert.equal(again.id, o.id, 'same requestId returns the same order');

  s.payLater = await ok(call('POST', '/api/orders', { token: s.kiosk, body: { orderType: 'Take Away', lines: [{ productId: burger.id, qty: 1 }], payLater: true } }));
  assert.equal(s.payLater.status, 'AWAITING_PAYMENT');
  assert.equal(s.payLater.total, 27500);
});

test('cashier: PIN rules, shift required, split payment of a kiosk order', async () => {
  assert.equal((await call('POST', '/api/staff/login', { token: s.cashier, body: { pin: '2222' } })).status, 403, 'kitchen staff cannot use the till');
  assert.equal((await call('POST', '/api/staff/login', { token: s.kiosk, body: { pin: '1111' } })).status, 403);
  const login = await ok(call('POST', '/api/staff/login', { token: s.cashier, body: { pin: '1111' } }));
  s.cashierStaff = login.token;
  assert.equal((await call('GET', '/api/shift', { token: s.kitchen, staff: s.cashierStaff })).status, 401, 'session is bound to its device');

  const pay = { payments: [{ method: 'Cash', amount: 7500, tendered: 10000 }, { method: 'Card', amount: 20000, ref: 'CRD-2' }] };
  assert.equal((await call('POST', `/api/orders/${s.payLater.id}/pay`, { token: s.cashier, staff: s.cashierStaff, body: pay })).status, 409);
  await ok(call('POST', '/api/shift/open', { token: s.cashier, staff: s.cashierStaff, body: { openingFloat: 200000 } }));
  const bad = await call('POST', `/api/orders/${s.payLater.id}/pay`, { token: s.cashier, staff: s.cashierStaff, body: { payments: [{ method: 'Cash', amount: 1000 }] } });
  assert.equal(bad.status, 409);
  const paid = await ok(call('POST', `/api/orders/${s.payLater.id}/pay`, { token: s.cashier, staff: s.cashierStaff, body: pay }));
  assert.equal(paid.status, 'PREPARING');
  assert.equal(paid.payments[0].change, 2500);
});

test('cashier: counter order with a manual discount needs a manager PIN', async () => {
  const lines = [{ productId: s.burger.id, optionId: s.meal.id, qty: 2 }];
  const manual = { type: 'PCT', value: 20, reason: 'Long wait' };
  const q = await ok(call('POST', '/api/quote', { token: s.cashier, body: { lines, manual } }));
  assert.equal(q.manual.needsApproval, true);
  const body = { orderType: 'Eat In', lines, manual, payments: [{ method: 'Cash', amount: q.total, tendered: 100000 }] };
  const denied = await call('POST', '/api/orders', { token: s.cashier, staff: s.cashierStaff, body });
  assert.equal(denied.status, 403);
  assert.equal(denied.body.error, 'APPROVAL_REQUIRED');
  assert.equal((await call('POST', '/api/orders', { token: s.cashier, staff: s.cashierStaff, body: { ...body, approvalPin: '1111' } })).status, 403);
  s.counter = await ok(call('POST', '/api/orders', { token: s.cashier, staff: s.cashierStaff, body: { ...body, approvalPin: '9999' } }));
  assert.equal(s.counter.manualDiscount, 18000);
  assert.equal(s.counter.source, 'COUNTER');
});

test('kitchen bumps, cashier hands over', async () => {
  const k = await ok(call('POST', '/api/staff/login', { token: s.kitchen, body: { pin: '2222' } }));
  s.kitchenStaff = k.token;
  const ready = await ok(call('POST', `/api/orders/${s.counter.id}/status`, { token: s.kitchen, staff: k.token, body: { status: 'READY' } }));
  assert.equal(ready.status, 'READY');
  assert.equal((await call('POST', `/api/orders/${s.counter.id}/status`, { token: s.kitchen, staff: k.token, body: { status: 'COLLECTED' } })).status, 409);
  const board = await ok(call('GET', '/api/board'));
  assert.ok(board.ready.some((r) => r.number === s.counter.number));
  const done = await ok(call('POST', `/api/orders/${s.counter.id}/status`, { token: s.cashier, staff: s.cashierStaff, body: { status: 'COLLECTED' } }));
  assert.equal(done.status, 'COLLECTED');
});

test('refund one item in cash, cancel a paid card order', async () => {
  const line = s.counter.lines[0];
  const noPin = await call('POST', `/api/orders/${s.counter.id}/refund`, { token: s.cashier, staff: s.cashierStaff, body: { lines: [{ lineId: line.id, qty: 1 }], method: 'Cash', reason: 'Cold food' } });
  assert.equal(noPin.status, 403);
  const r = await ok(call('POST', `/api/orders/${s.counter.id}/refund`, { token: s.cashier, staff: s.cashierStaff, body: { lines: [{ lineId: line.id, qty: 1 }], method: 'Cash', reason: 'Cold food', approvalPin: '9999' } }));
  // one meal 45000, order discount 20% -> 36000, +10% tax -> 39600
  assert.equal(r.amount, 39600);
  assert.equal(r.order.lines[0].refundedQty, 1);
  const tooMany = await call('POST', `/api/orders/${s.counter.id}/refund`, { token: s.cashier, staff: s.cashierStaff, body: { lines: [{ lineId: line.id, qty: 2 }], method: 'Cash', reason: 'x', approvalPin: '9999' } });
  assert.equal(tooMany.status, 400);

  const c = await ok(call('POST', `/api/orders/${s.cardOrder.id}/cancel`, { token: s.cashier, staff: s.cashierStaff, body: { reason: 'Customer left', approvalPin: '9999' } }));
  assert.equal(c.status, 'CANCELLED');
  assert.equal(c.refunded, 89100);
  assert.equal(c.payments.at(-1).kind, 'REFUND');
  assert.equal(c.payments.at(-1).method, 'Card');
});

test('held orders round-trip', async () => {
  const held = await ok(call('POST', '/api/held', { token: s.cashier, staff: s.cashierStaff, body: { label: 'Table 4', cart: { orderType: 'Eat In', lines: [{ productId: s.burger.id, qty: 2 }] } } }));
  assert.equal(held.held.length, 1);
  const back = await ok(call('POST', `/api/held/${held.held[0].id}/recall`, { token: s.cashier, staff: s.cashierStaff }));
  assert.equal(back.cart.lines[0].qty, 2);
  assert.equal((await call('POST', `/api/held/${held.held[0].id}/recall`, { token: s.cashier, staff: s.cashierStaff })).status, 404);
});

test('cash drawer and shift close', async () => {
  await ok(call('POST', '/api/shift/cash', { token: s.cashier, staff: s.cashierStaff, body: { type: 'IN', amount: 50000, reason: 'Change top-up' } }));
  await ok(call('POST', '/api/shift/cash', { token: s.cashier, staff: s.cashierStaff, body: { type: 'OUT', amount: 20000, reason: 'Supplier' } }));
  const state = await ok(call('GET', '/api/shift', { token: s.cashier, staff: s.cashierStaff }));
  const cashSales = 7500 + s.counter.total;
  assert.equal(state.shift.cashSales, cashSales);
  assert.equal(state.shift.expectedCash, 200000 + cashSales - 39600 + 50000 - 20000);
  const closed = await ok(call('POST', '/api/shift/close', { token: s.cashier, staff: s.cashierStaff, body: { countedCash: state.shift.expectedCash - 1000 } }));
  assert.equal(closed.shift.difference, -1000);
  assert.equal((await call('POST', '/api/shift/cash', { token: s.cashier, staff: s.cashierStaff, body: { type: 'IN', amount: 1, reason: 'x' } })).status, 409);
});

test('reports and CSV', async () => {
  for (const name of ['sales', 'products', 'payments', 'promotions', 'staff', 'kitchen', 'shifts']) {
    const r = await ok(call('GET', `/admin/api/reports/${name}`, { admin: true }));
    assert.equal(r.name, name);
  }
  const sales = await ok(call('GET', '/admin/api/reports/sales', { admin: true }));
  assert.equal(sales.totals.orders, 2, 'the cancelled card order is not a sale');
  const promos = await ok(call('GET', '/admin/api/reports/promotions', { admin: true }));
  assert.equal(promos.manual.length, 1);
  const csv = await call('GET', '/admin/api/reports/products?format=csv', { admin: true });
  assert.match(csv.body, /^product,category,quantity,revenue,share/);
  const ov = await ok(call('GET', '/admin/api/overview', { admin: true }));
  assert.equal(ov.counts.preparing, 1);
  assert.equal(ov.devices.length, 3);
});

test('a price change reaches devices through the catalog version', async () => {
  const before = await ok(call('GET', '/api/sync', { token: s.kiosk }));
  const products = await ok(call('GET', '/admin/api/products', { admin: true }));
  const p = products.find((x) => x.id === s.burger.id);
  await ok(call('PUT', `/admin/api/products/${p.id}`, { admin: true, body: { ...p, price: 26000 } }));
  const after = await ok(call('GET', `/api/sync?since=${before.version}`, { token: s.kiosk }));
  assert.notEqual(after.catalogVersion, before.catalogVersion);
  const q = await ok(call('POST', '/api/quote', { token: s.kiosk, body: { lines: [{ productId: p.id, qty: 1 }] } }));
  assert.equal(q.subtotal, 26000);
});

test('revoked devices and deactivated staff lose access', async () => {
  const devices = await ok(call('GET', '/admin/api/devices', { admin: true }));
  const kitchen = devices.find((d) => d.role === 'kitchen');
  await ok(call('DELETE', `/admin/api/devices/${kitchen.id}`, { admin: true }));
  assert.equal((await call('GET', '/api/sync', { token: s.kitchen })).status, 401);
  const staff = await ok(call('GET', '/admin/api/staff', { admin: true }));
  const cashier = staff.find((x) => x.role === 'cashier');
  await ok(call('DELETE', `/admin/api/staff/${cashier.id}`, { admin: true }));
  assert.equal((await call('GET', '/api/shift', { token: s.cashier, staff: s.cashierStaff })).status, 401);
  const managers = staff.filter((x) => x.role === 'manager');
  assert.equal((await call('DELETE', `/admin/api/staff/${managers[0].id}`, { admin: true })).status, 400, 'last manager stays');
});

test('wrong PINs lock the device for a while', async () => {
  for (let i = 0; i < 5; i++) await call('POST', '/api/staff/login', { token: s.cashier, body: { pin: '0000' } });
  const locked = await call('POST', '/api/staff/login', { token: s.cashier, body: { pin: '9999' } });
  assert.equal(locked.status, 429);
});

test('guessing pairing codes is locked out', async () => {
  let last;
  for (let i = 0; i < 11; i++) last = await call('POST', '/api/devices/pair', { body: { code: String(100000 + i) } });
  assert.equal(last.status, 429);
});

test('static files cannot escape the public folder', async () => {
  const res = await fetch(base + '/admin/..%2f..%2fserver.js');
  assert.equal(res.status, 404);
});
