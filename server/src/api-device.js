'use strict';

const db = require('./db');
const auth = require('./auth');
const orders = require('./orders');
const { httpError, Limiter, clientIp } = require('./http');

// A pairing code is 6 digits and valid for 10 minutes; this keeps guessing from one address impractical.
const pairLimiter = new Limiter(10, 5 * 60_000);

function bearer(req) {
  const h = String(req.headers.authorization || '');
  return h.startsWith('Bearer ') ? h.slice(7).trim() : null;
}

function device(ctx) {
  const d = auth.deviceByToken(bearer(ctx.req));
  if (!d) throw httpError(401, 'UNPAIRED', 'This device is not paired with the store server.');
  return d;
}

/** Staff session bound to this device, or null. */
function staffOf(ctx, d) {
  const s = auth.sessionStaff(ctx.req.headers['x-staff-token'], 'staff');
  return s && s.deviceId === d.id ? s : null;
}

function needStaff(ctx, d) {
  const s = staffOf(ctx, d);
  if (!s) throw httpError(401, 'SIGNED_OUT', 'Sign in with your PIN.');
  return s;
}

module.exports = function registerDeviceApi(router) {
  router.add('GET', '/api/ping', () => ({ ok: true, app: 'bunrun-server', storeName: db.setting('store_name') }));

  router.add('POST', '/api/devices/pair', (ctx) => {
    const paired = pairLimiter.guard(clientIp(ctx.req), () => auth.pairDevice(ctx.body.code));
    return { ...paired, settings: db.settingsObject() };
  });

  router.add('GET', '/api/board', () => orders.board());

  router.add('GET', '/api/device', (ctx) => {
    const d = device(ctx);
    return { device: d, settings: db.settingsObject(), staff: staffOf(ctx, d) };
  });

  router.add('POST', '/api/device/verify-manager', (ctx) => {
    const d = device(ctx);
    const m = auth.requireManagerPin(String(ctx.body.pin || ''), d.id);
    return { ok: true, manager: { id: m.id, name: m.name } };
  });

  router.add('GET', '/api/catalog', (ctx) => {
    device(ctx);
    return orders.catalog();
  });

  router.add('GET', '/api/sync', (ctx) => {
    device(ctx);
    return orders.sync(ctx.query.since);
  });

  router.add('POST', '/api/quote', (ctx) => {
    const d = device(ctx);
    if (d.role === 'kiosk' && ctx.body.manual) throw httpError(403, 'FORBIDDEN', 'The kiosk cannot apply manual discounts.');
    return orders.quote(ctx.body);
  });

  router.add('POST', '/api/staff/login', (ctx) => auth.staffLogin(device(ctx), String(ctx.body.pin || '')));

  router.add('POST', '/api/staff/logout', (ctx) => {
    device(ctx);
    auth.endSession(ctx.req.headers['x-staff-token']);
    return { ok: true };
  });

  router.add('GET', '/api/staff/me', (ctx) => ({ staff: needStaff(ctx, device(ctx)) }));

  router.add('POST', '/api/orders', (ctx) => {
    const d = device(ctx);
    return orders.createOrder({ device: d, staff: d.role === 'kiosk' ? null : needStaff(ctx, d), body: ctx.body });
  });

  router.add('POST', '/api/orders/:id/pay', (ctx) => {
    const d = device(ctx);
    return orders.payOrder({ device: d, staff: needStaff(ctx, d), id: ctx.params.id, body: ctx.body });
  });

  router.add('POST', '/api/orders/:id/status', (ctx) => {
    const d = device(ctx);
    return orders.setStatus({ device: d, staff: needStaff(ctx, d), id: ctx.params.id, status: ctx.body.status });
  });

  router.add('POST', '/api/orders/:id/cancel', (ctx) => {
    const d = device(ctx);
    return orders.cancelOrder({ device: d, staff: needStaff(ctx, d), id: ctx.params.id, body: ctx.body });
  });

  router.add('POST', '/api/orders/:id/refund', (ctx) => {
    const d = device(ctx);
    return orders.refundItems({ device: d, staff: needStaff(ctx, d), id: ctx.params.id, body: ctx.body });
  });

  router.add('GET', '/api/held', (ctx) => {
    const d = device(ctx);
    needStaff(ctx, d);
    return { held: orders.listHeld() };
  });

  router.add('POST', '/api/held', (ctx) => {
    const d = device(ctx);
    return { held: orders.holdOrder({ device: d, staff: needStaff(ctx, d), body: ctx.body }) };
  });

  router.add('POST', '/api/held/:id/recall', (ctx) => {
    const d = device(ctx);
    return orders.recallHeld({ device: d, staff: needStaff(ctx, d), id: ctx.params.id });
  });

  router.add('GET', '/api/shift', (ctx) => {
    const d = device(ctx);
    return orders.shiftState({ device: d, staff: needStaff(ctx, d) });
  });

  router.add('POST', '/api/shift/open', (ctx) => {
    const d = device(ctx);
    return orders.openShift({ device: d, staff: needStaff(ctx, d), body: ctx.body });
  });

  router.add('POST', '/api/shift/cash', (ctx) => {
    const d = device(ctx);
    return orders.cashMovement({ device: d, staff: needStaff(ctx, d), body: ctx.body });
  });

  router.add('POST', '/api/shift/close', (ctx) => {
    const d = device(ctx);
    return orders.closeShift({ device: d, staff: needStaff(ctx, d), body: ctx.body });
  });

  router.add('POST', '/api/payment-attempts', (ctx) => orders.recordAttempt({ device: device(ctx), body: ctx.body }));
};
