'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { priceCart, campaignActive } = require('../src/pricing');

const settings = { taxPct: 10, manualPinAbovePct: 10 };
const meal = new Map([[1, { id: 1, label: 'Item only', extra: 0 }], [2, { id: 2, label: 'Meal', extra: 20000 }]]);
const products = new Map([
  [10, { id: 10, category_id: 1, name: 'Burger', price: 25000, active: true, options: meal }],
  [20, { id: 20, category_id: 2, name: 'Cola', price: 12000, active: true, options: new Map() }],
  [30, { id: 30, category_id: 2, name: 'Hidden', price: 5000, active: false, options: new Map() }],
]);
// Wednesday 2026-12-02 16:00 local
const wed16 = new Date(2026, 11, 2, 16, 0);
const camp = (over) => ({ id: 1, name: 'C', active: 1, type: 'PCT', value: 20, buy_qty: 0, get_qty: 0, days: '1234567', starts_on: null, ends_on: null, start_time: null, end_time: null, targets: [{ category_id: 2 }], ...over });

test('plain cart: subtotal, tax and total', () => {
  const q = priceCart({ cart: [{ productId: 10, optionId: 2, qty: 2 }, { productId: 20, qty: 1 }], products, campaigns: [], settings, now: wed16 });
  assert.equal(q.subtotal, 2 * 45000 + 12000);
  assert.equal(q.tax, Math.round(102000 * 0.1));
  assert.equal(q.total, 102000 + 10200);
  assert.deepEqual(q.errors, []);
});

test('option defaults to the first one and invalid lines are reported', () => {
  const q = priceCart({ cart: [{ productId: 10, qty: 1 }, { productId: 30, qty: 1 }, { productId: 20, qty: 0 }], products, campaigns: [], settings, now: wed16 });
  assert.equal(q.lines.length, 1);
  assert.equal(q.lines[0].optionLabel, 'Item only');
  assert.equal(q.errors.length, 2);
});

test('campaign time window, weekday and date range', () => {
  const c = camp({ days: '12345', start_time: '15:00', end_time: '17:00' });
  assert.equal(campaignActive(c, wed16), true);
  assert.equal(campaignActive(c, new Date(2026, 11, 2, 17, 0)), false, 'end time is exclusive');
  assert.equal(campaignActive(c, new Date(2026, 11, 6, 16, 0)), false, 'Sunday is not in 12345');
  assert.equal(campaignActive(camp({ ends_on: '2026-12-01' }), wed16), false);
  assert.equal(campaignActive(camp({ start_time: '22:00', end_time: '02:00' }), new Date(2026, 11, 2, 1, 0)), true, 'overnight window');
});

test('best single campaign per line; BXGY gives whole free units', () => {
  const pct = camp({ id: 1, name: '20% drinks', value: 20 });
  const bxgy = camp({ id: 2, name: 'Buy 2 get 1', type: 'BXGY', buy_qty: 2, get_qty: 1 });
  const q = priceCart({ cart: [{ productId: 20, qty: 3 }], products, campaigns: [pct, bxgy], settings, now: wed16 });
  // 20% of 36000 = 7200; BXGY = one free cola = 12000 -> BXGY wins
  assert.equal(q.lines[0].lineDiscount, 12000);
  assert.equal(q.lines[0].campaignName, 'Buy 2 get 1');
  const q2 = priceCart({ cart: [{ productId: 20, qty: 2 }], products, campaigns: [pct, bxgy], settings, now: wed16 });
  assert.equal(q2.lines[0].lineDiscount, 4800, 'two colas: BXGY gives nothing, 20% applies');
});

test('voucher: minimum spend, limits, dates', () => {
  const v = { id: 7, code: 'WELCOME10', type: 'PCT', value: 10, min_spend: 50000, max_uses: 2, used_count: 0, valid_from: null, valid_to: null, active: 1 };
  const small = priceCart({ cart: [{ productId: 20, qty: 1 }], products, campaigns: [], voucher: v, voucherCode: 'welcome10', settings, now: wed16 });
  assert.equal(small.voucher.applied, false);
  assert.match(small.voucher.message, /Spend at least/);
  const big = priceCart({ cart: [{ productId: 10, optionId: 2, qty: 2 }], products, campaigns: [], voucher: v, voucherCode: 'WELCOME10', settings, now: wed16 });
  assert.equal(big.voucher.applied, true);
  assert.equal(big.voucher.discount, 9000);
  assert.equal(big.total, 81000 + 8100);
  const used = priceCart({ cart: [{ productId: 10, optionId: 2, qty: 2 }], products, campaigns: [], voucher: { ...v, used_count: 2 }, voucherCode: 'WELCOME10', settings, now: wed16 });
  assert.match(used.voucher.message, /fully used/);
  const expired = priceCart({ cart: [{ productId: 10, optionId: 2, qty: 2 }], products, campaigns: [], voucher: { ...v, valid_to: '2026-12-01' }, voucherCode: 'WELCOME10', settings, now: wed16 });
  assert.match(expired.voucher.message, /expired/);
});

test('manual discount replaces the voucher and needs approval above the threshold', () => {
  const v = { id: 7, code: 'V', type: 'AMOUNT', value: 5000, min_spend: 0, max_uses: null, used_count: 0, active: 1 };
  const q = priceCart({ cart: [{ productId: 10, qty: 4 }], products, campaigns: [], voucher: v, voucherCode: 'V', manual: { type: 'PCT', value: 15, reason: 'Complaint' }, settings, now: wed16 });
  assert.equal(q.voucher.applied, false);
  assert.equal(q.manual.discount, 15000);
  assert.equal(q.manual.needsApproval, true);
  const small = priceCart({ cart: [{ productId: 10, qty: 4 }], products, campaigns: [], manual: { type: 'AMOUNT', value: 10000, reason: 'Regular' }, settings, now: wed16 });
  assert.equal(small.manual.needsApproval, false, '10% exactly does not need a PIN');
  const noReason = priceCart({ cart: [{ productId: 10, qty: 1 }], products, campaigns: [], manual: { type: 'PCT', value: 5 }, settings, now: wed16 });
  assert.equal(noReason.errors.length, 1);
});

test('discounts never push a total below zero', () => {
  const q = priceCart({ cart: [{ productId: 20, qty: 1 }], products, campaigns: [camp({ type: 'AMOUNT', value: 99999 })], manual: { type: 'AMOUNT', value: 50000, reason: 'Free' }, settings, now: wed16 });
  assert.equal(q.lines[0].lineDiscount, 12000);
  assert.equal(q.manual.discount, 0);
  assert.equal(q.total, 0);
});
