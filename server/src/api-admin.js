'use strict';

const db = require('./db');
const auth = require('./auth');
const orders = require('./orders');
const reports = require('./reports');
const { httpError, sendText, parseCookies, Limiter, clientIp } = require('./http');

const COOKIE = 'bo';
const loginLimiter = new Limiter(8, 60_000);
const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;
const TIME_RE = /^([01]\d|2[0-3]):[0-5]\d$/;

const text = (v, max = 120) => String(v ?? '').trim().slice(0, max);
const int = (v) => (v === '' || v == null ? NaN : Math.round(Number(v)));
const flag = (v) => (v ? 1 : 0);
const optDate = (v, label) => {
  const s = text(v, 10);
  if (!s) return null;
  if (!DATE_RE.test(s)) throw httpError(400, 'BAD_DATE', `${label} must be a date like 2026-12-04.`);
  return s;
};
const optTime = (v, label) => {
  const s = text(v, 5);
  if (!s) return null;
  if (!TIME_RE.test(s)) throw httpError(400, 'BAD_TIME', `${label} must be a time like 15:00.`);
  return s;
};
const need = (cond, code, message) => {
  if (!cond) throw httpError(400, code, message);
};

function admin(ctx) {
  const s = auth.sessionStaff(parseCookies(ctx.req)[COOKIE], 'admin');
  if (!s) throw httpError(401, 'SIGNED_OUT', 'Your session has ended. Sign in again.');
  return s;
}

function catalogChanged() {
  db.bump('catalog_version');
}

// ---------------------------------------------------------------- validators
function categoryInput(b) {
  const name = text(b.name, 60);
  need(name, 'NAME', 'Give the category a name.');
  return { name, sort: Number.isFinite(int(b.sort)) ? int(b.sort) : 0, active: flag(b.active ?? true) };
}

function productInput(b) {
  const name = text(b.name, 80);
  const price = int(b.price);
  need(name, 'NAME', 'Give the product a name.');
  need(Number.isInteger(price) && price >= 0, 'PRICE', 'Enter a price of 0 or more.');
  need(db.one('SELECT 1 FROM categories WHERE id = ?', int(b.categoryId)), 'CATEGORY', 'Choose a category.');
  const group = b.optionGroupId ? int(b.optionGroupId) : null;
  if (group) need(db.one('SELECT 1 FROM option_groups WHERE id = ?', group), 'OPTIONS', 'That option group no longer exists.');
  return {
    category_id: int(b.categoryId), name, description: text(b.description, 200), price,
    picture: text(b.picture, 16), option_group_id: group, popular: flag(b.popular), active: flag(b.active ?? true),
    sort: Number.isFinite(int(b.sort)) ? int(b.sort) : 0,
  };
}

function campaignInput(b) {
  const name = text(b.name, 80);
  need(name, 'NAME', 'Give the campaign a name.');
  need(['PCT', 'AMOUNT', 'BXGY'].includes(b.type), 'TYPE', 'Choose a campaign type.');
  const value = int(b.value);
  const buy = int(b.buyQty);
  const get = int(b.getQty);
  if (b.type === 'PCT') need(value >= 1 && value <= 100, 'VALUE', 'Percentage must be from 1 to 100.');
  if (b.type === 'AMOUNT') need(value >= 1, 'VALUE', 'Enter the amount off.');
  if (b.type === 'BXGY') need(buy >= 1 && get >= 1, 'VALUE', 'Enter how many to buy and how many are free.');
  const days = [...new Set(String(b.days || '').replace(/[^1-7]/g, ''))].sort().join('');
  need(days, 'DAYS', 'Pick at least one day of the week.');
  const startsOn = optDate(b.startsOn, 'Start date');
  const endsOn = optDate(b.endsOn, 'End date');
  if (startsOn && endsOn) need(startsOn <= endsOn, 'DATES', 'The end date is before the start date.');
  const startTime = optTime(b.startTime, 'Start time');
  const endTime = optTime(b.endTime, 'End time');
  const productIds = (Array.isArray(b.productIds) ? b.productIds : []).map(int).filter(Number.isInteger);
  const categoryIds = (Array.isArray(b.categoryIds) ? b.categoryIds : []).map(int).filter(Number.isInteger);
  need(productIds.length || categoryIds.length, 'TARGETS', 'Choose the products or categories this campaign applies to.');
  return {
    row: {
      name, type: b.type, value: b.type === 'BXGY' ? 0 : value, buy_qty: b.type === 'BXGY' ? buy : 0,
      get_qty: b.type === 'BXGY' ? get : 0, starts_on: startsOn, ends_on: endsOn, days, start_time: startTime,
      end_time: endTime, banner: text(b.banner, 120), active: flag(b.active ?? true),
    },
    productIds,
    categoryIds,
  };
}

function voucherInput(b) {
  const code = text(b.code, 32).toUpperCase().replace(/\s+/g, '');
  need(/^[A-Z0-9_-]{3,32}$/.test(code), 'CODE', 'Codes use 3–32 letters, numbers, - or _.');
  need(['PCT', 'AMOUNT'].includes(b.type), 'TYPE', 'Choose percentage or amount off.');
  const value = int(b.value);
  if (b.type === 'PCT') need(value >= 1 && value <= 100, 'VALUE', 'Percentage must be from 1 to 100.');
  else need(value >= 1, 'VALUE', 'Enter the amount off.');
  const minSpend = b.minSpend === '' || b.minSpend == null ? 0 : int(b.minSpend);
  need(minSpend >= 0, 'MIN', 'Minimum spend cannot be negative.');
  const maxUses = b.maxUses === '' || b.maxUses == null ? null : int(b.maxUses);
  if (maxUses != null) need(maxUses >= 1, 'MAX', 'Usage limit must be 1 or more, or empty for no limit.');
  const validFrom = optDate(b.validFrom, 'Valid from');
  const validTo = optDate(b.validTo, 'Valid to');
  if (validFrom && validTo) need(validFrom <= validTo, 'DATES', 'The end date is before the start date.');
  return { code, type: b.type, value, min_spend: minSpend, max_uses: maxUses, valid_from: validFrom, valid_to: validTo, active: flag(b.active ?? true) };
}

function staffInput(b, existing) {
  const name = text(b.name, 60);
  need(name, 'NAME', 'Enter a name.');
  need(['manager', 'cashier', 'kitchen'].includes(b.role), 'ROLE', 'Choose a role.');
  const out = { name, role: b.role, active: flag(b.active ?? true) };
  const pin = text(b.pin, 4);
  if (pin || !existing) {
    need(auth.validPin(pin), 'PIN', 'The PIN must be exactly 4 digits.');
    const lookup = auth.pinLookup(pin);
    const clash = db.one('SELECT id FROM staff WHERE pin_lookup = ? AND id != ?', lookup, existing ? existing.id : 0);
    need(!clash, 'PIN_TAKEN', 'Another staff member already uses that PIN.');
    out.pin_lookup = lookup;
  }
  if (b.role === 'manager') {
    const email = text(b.email, 120).toLowerCase();
    need(/^[^@\s]+@[^@\s]+$/.test(email), 'EMAIL', 'Managers need an email to sign in to the backoffice.');
    const clash = db.one('SELECT id FROM staff WHERE email = ? AND id != ?', email, existing ? existing.id : 0);
    need(!clash, 'EMAIL_TAKEN', 'Another manager already uses that email.');
    out.email = email;
    const pw = String(b.password || '');
    if (pw || !existing || !existing.password_hash) {
      need(pw.length >= 8, 'PASSWORD', 'The password must be at least 8 characters.');
      out.password_hash = auth.hashPassword(pw);
    }
  } else {
    out.email = null;
    out.password_hash = null;
  }
  return out;
}

function update(table, id, row) {
  const keys = Object.keys(row);
  db.run(`UPDATE ${table} SET ${keys.map((k) => `${k} = ?`).join(', ')} WHERE id = ?`, ...keys.map((k) => row[k]), id);
}

function insert(table, row) {
  const keys = Object.keys(row);
  return Number(db.run(`INSERT INTO ${table}(${keys.join(', ')}) VALUES (${keys.map(() => '?').join(', ')})`,
    ...keys.map((k) => row[k])).lastInsertRowid);
}

function exists(table, id) {
  const row = db.one(`SELECT * FROM ${table} WHERE id = ?`, int(id));
  if (!row) throw httpError(404, 'NOT_FOUND', 'That item no longer exists.');
  return row;
}

// ---------------------------------------------------------------- list shapes
const listCategories = () => db.all(`SELECT c.id, c.name, c.sort, c.active,
  (SELECT COUNT(*) FROM products p WHERE p.category_id = c.id) AS products FROM categories c ORDER BY c.sort, c.id`);

const listProducts = () => db.all(`SELECT p.id, p.category_id AS categoryId, c.name AS category, p.name, p.description, p.price,
  p.picture, p.option_group_id AS optionGroupId, g.name AS optionGroup, p.popular, p.active, p.sort
  FROM products p JOIN categories c ON c.id = p.category_id LEFT JOIN option_groups g ON g.id = p.option_group_id
  ORDER BY c.sort, p.sort, p.id`);

function listOptionGroups() {
  const opts = db.all('SELECT id, group_id, label, extra FROM options ORDER BY sort, id');
  return db.all(`SELECT g.id, g.name, (SELECT COUNT(*) FROM products p WHERE p.option_group_id = g.id) AS products
                 FROM option_groups g ORDER BY g.id`)
    .map((g) => ({ ...g, options: opts.filter((o) => o.group_id === g.id).map(({ group_id, ...o }) => o) }));
}

function listCampaigns() {
  const targets = db.all('SELECT * FROM campaign_targets');
  const now = new Date();
  return db.all('SELECT * FROM campaigns ORDER BY active DESC, id DESC').map((c) => {
    const t = targets.filter((x) => x.campaign_id === c.id);
    const live = require('./pricing').campaignActive({ ...c, targets: t }, now);
    return {
      id: c.id, name: c.name, type: c.type, value: c.value, buyQty: c.buy_qty, getQty: c.get_qty,
      startsOn: c.starts_on, endsOn: c.ends_on, days: c.days, startTime: c.start_time, endTime: c.end_time,
      banner: c.banner, active: c.active, liveNow: live,
      productIds: t.filter((x) => x.product_id != null).map((x) => x.product_id),
      categoryIds: t.filter((x) => x.category_id != null).map((x) => x.category_id),
    };
  });
}

const listVouchers = () => db.all(`SELECT id, code, type, value, min_spend AS minSpend, max_uses AS maxUses, used_count AS usedCount,
  valid_from AS validFrom, valid_to AS validTo, active FROM vouchers ORDER BY active DESC, code`);

const listStaff = () => db.all(`SELECT id, name, role, email, active, created_at AS createdAt FROM staff
  ORDER BY active DESC, CASE role WHEN 'manager' THEN 0 WHEN 'cashier' THEN 1 ELSE 2 END, name`);

const listDevices = () => db.all(`SELECT id, name, role, paired_at AS pairedAt, last_seen AS lastSeen FROM devices
  WHERE revoked = 0 ORDER BY role, name`).map((d) => ({ ...d, online: d.lastSeen != null && Date.now() - d.lastSeen < 90_000 }));

// ---------------------------------------------------------------- routes
module.exports = function registerAdminApi(router) {
  router.add('POST', '/admin/api/login', (ctx) => {
    const { token, staff } = loginLimiter.guard(clientIp(ctx.req), () => auth.adminLogin(ctx.body.email, ctx.body.password));
    ctx.setCookie(`${COOKIE}=${token}; HttpOnly; SameSite=Strict; Path=/; Max-Age=43200`);
    return { staff };
  });

  router.add('POST', '/admin/api/logout', (ctx) => {
    auth.endSession(parseCookies(ctx.req)[COOKIE]);
    ctx.setCookie(`${COOKIE}=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0`);
    return { ok: true };
  });

  router.add('GET', '/admin/api/me', (ctx) => {
    const port = ctx.req.socket.localPort;
    const addresses = [];
    for (const list of Object.values(require('node:os').networkInterfaces())) {
      for (const a of list || []) if (a.family === 'IPv4' && !a.internal) addresses.push(`${a.address}:${port}`);
    }
    return { staff: admin(ctx), storeName: db.setting('store_name'), serverAddresses: addresses };
  });

  router.add('GET', '/admin/api/overview', (ctx) => {
    admin(ctx);
    return reports.overview();
  });

  // ---- orders
  router.add('GET', '/admin/api/orders', (ctx) => {
    admin(ctx);
    const r = reports.range(ctx.query);
    const where = ['o.created_at >= ?', 'o.created_at < ?'];
    const params = [r.start, r.end];
    if (ctx.query.status) {
      where.push('o.status = ?');
      params.push(String(ctx.query.status));
    }
    if (ctx.query.number) {
      where.push('o.number = ?');
      params.push(String(ctx.query.number).trim());
    }
    return { from: r.from, to: r.to, orders: orders.loadOrders(where.join(' AND '), params, 'o.created_at DESC').slice(0, 500) };
  });

  router.add('GET', '/admin/api/orders/:id', (ctx) => {
    admin(ctx);
    return orders.orderById(ctx.params.id);
  });

  // ---- categories
  router.add('GET', '/admin/api/categories', (ctx) => {
    admin(ctx);
    return listCategories();
  });
  router.add('POST', '/admin/api/categories', (ctx) => {
    admin(ctx);
    insert('categories', categoryInput(ctx.body));
    catalogChanged();
    return listCategories();
  });
  router.add('PUT', '/admin/api/categories/:id', (ctx) => {
    admin(ctx);
    const c = exists('categories', ctx.params.id);
    update('categories', c.id, categoryInput(ctx.body));
    catalogChanged();
    return listCategories();
  });
  router.add('DELETE', '/admin/api/categories/:id', (ctx) => {
    admin(ctx);
    const c = exists('categories', ctx.params.id);
    if (db.one('SELECT 1 FROM products WHERE category_id = ?', c.id)) {
      throw httpError(409, 'IN_USE', `Move or delete the products in ${c.name} first, or hide the category instead.`);
    }
    db.run('DELETE FROM categories WHERE id = ?', c.id);
    catalogChanged();
    return listCategories();
  });

  // ---- option groups
  router.add('GET', '/admin/api/option-groups', (ctx) => {
    admin(ctx);
    return listOptionGroups();
  });
  const saveGroup = (id, b) => {
    const name = text(b.name, 60);
    need(name, 'NAME', 'Give the option group a name.');
    const opts = (Array.isArray(b.options) ? b.options : []).map((o) => ({ id: o.id ? int(o.id) : null, label: text(o.label, 60), extra: int(o.extra) || 0 }));
    need(opts.length && opts.every((o) => o.label), 'OPTIONS', 'Add at least one option, and give every option a label.');
    need(opts.every((o) => o.extra >= 0), 'EXTRA', 'Extra prices cannot be negative.');
    db.tx(() => {
      const gid = id ?? insert('option_groups', { name });
      if (id) db.run('UPDATE option_groups SET name = ? WHERE id = ?', name, id);
      const keep = opts.filter((o) => o.id).map((o) => o.id);
      db.run(`DELETE FROM options WHERE group_id = ? AND id NOT IN (${keep.map(() => '?').join(',') || 'NULL'})`, gid, ...keep);
      opts.forEach((o, i) => {
        if (o.id) db.run('UPDATE options SET label = ?, extra = ?, sort = ? WHERE id = ? AND group_id = ?', o.label, o.extra, i, o.id, gid);
        else db.run('INSERT INTO options(group_id, label, extra, sort) VALUES (?, ?, ?, ?)', gid, o.label, o.extra, i);
      });
      db.bump('catalog_version');
    });
    return listOptionGroups();
  };
  router.add('POST', '/admin/api/option-groups', (ctx) => {
    admin(ctx);
    return saveGroup(null, ctx.body);
  });
  router.add('PUT', '/admin/api/option-groups/:id', (ctx) => {
    admin(ctx);
    return saveGroup(exists('option_groups', ctx.params.id).id, ctx.body);
  });
  router.add('DELETE', '/admin/api/option-groups/:id', (ctx) => {
    admin(ctx);
    const g = exists('option_groups', ctx.params.id);
    db.run('DELETE FROM option_groups WHERE id = ?', g.id);
    catalogChanged();
    return listOptionGroups();
  });

  // ---- products
  router.add('GET', '/admin/api/products', (ctx) => {
    admin(ctx);
    return listProducts();
  });
  router.add('POST', '/admin/api/products', (ctx) => {
    admin(ctx);
    insert('products', productInput(ctx.body));
    catalogChanged();
    return listProducts();
  });
  router.add('PUT', '/admin/api/products/:id', (ctx) => {
    admin(ctx);
    const p = exists('products', ctx.params.id);
    update('products', p.id, productInput(ctx.body));
    catalogChanged();
    return listProducts();
  });
  router.add('DELETE', '/admin/api/products/:id', (ctx) => {
    admin(ctx);
    const p = exists('products', ctx.params.id);
    db.run('DELETE FROM products WHERE id = ?', p.id);
    catalogChanged();
    return listProducts();
  });

  // ---- campaigns
  router.add('GET', '/admin/api/campaigns', (ctx) => {
    admin(ctx);
    return listCampaigns();
  });
  const saveCampaign = (id, b) => {
    const { row, productIds, categoryIds } = campaignInput(b);
    db.tx(() => {
      const cid = id ?? insert('campaigns', row);
      if (id) update('campaigns', id, row);
      db.run('DELETE FROM campaign_targets WHERE campaign_id = ?', cid);
      for (const p of productIds) db.run('INSERT INTO campaign_targets(campaign_id, product_id) VALUES (?, ?)', cid, p);
      for (const c of categoryIds) db.run('INSERT INTO campaign_targets(campaign_id, category_id) VALUES (?, ?)', cid, c);
      db.bump('catalog_version');
    });
    return listCampaigns();
  };
  router.add('POST', '/admin/api/campaigns', (ctx) => {
    admin(ctx);
    return saveCampaign(null, ctx.body);
  });
  router.add('PUT', '/admin/api/campaigns/:id', (ctx) => {
    admin(ctx);
    return saveCampaign(exists('campaigns', ctx.params.id).id, ctx.body);
  });
  router.add('DELETE', '/admin/api/campaigns/:id', (ctx) => {
    admin(ctx);
    db.run('DELETE FROM campaigns WHERE id = ?', exists('campaigns', ctx.params.id).id);
    catalogChanged();
    return listCampaigns();
  });

  // ---- vouchers
  router.add('GET', '/admin/api/vouchers', (ctx) => {
    admin(ctx);
    return listVouchers();
  });
  router.add('POST', '/admin/api/vouchers', (ctx) => {
    admin(ctx);
    const row = voucherInput(ctx.body);
    need(!db.one('SELECT 1 FROM vouchers WHERE code = ?', row.code), 'CODE_TAKEN', 'A voucher with that code already exists.');
    insert('vouchers', row);
    return listVouchers();
  });
  router.add('PUT', '/admin/api/vouchers/:id', (ctx) => {
    admin(ctx);
    const v = exists('vouchers', ctx.params.id);
    const row = voucherInput(ctx.body);
    need(!db.one('SELECT 1 FROM vouchers WHERE code = ? AND id != ?', row.code, v.id), 'CODE_TAKEN', 'A voucher with that code already exists.');
    update('vouchers', v.id, row);
    return listVouchers();
  });
  router.add('DELETE', '/admin/api/vouchers/:id', (ctx) => {
    admin(ctx);
    const v = exists('vouchers', ctx.params.id);
    if (db.one('SELECT 1 FROM orders WHERE voucher_id = ?', v.id)) {
      db.run('UPDATE vouchers SET active = 0 WHERE id = ?', v.id); // keep history for reports
    } else {
      db.run('DELETE FROM vouchers WHERE id = ?', v.id);
    }
    return listVouchers();
  });

  // ---- staff
  router.add('GET', '/admin/api/staff', (ctx) => {
    admin(ctx);
    return listStaff();
  });
  const managersLeftWithout = (id) => db.one(
    "SELECT COUNT(*) AS n FROM staff WHERE role = 'manager' AND active = 1 AND email IS NOT NULL AND id != ?", id).n;
  router.add('POST', '/admin/api/staff', (ctx) => {
    admin(ctx);
    insert('staff', { ...staffInput(ctx.body, null), created_at: Date.now() });
    return listStaff();
  });
  router.add('PUT', '/admin/api/staff/:id', (ctx) => {
    admin(ctx);
    const s = exists('staff', ctx.params.id);
    const row = staffInput(ctx.body, s);
    if (s.role === 'manager' && (row.role !== 'manager' || !row.active)) {
      need(managersLeftWithout(s.id) > 0, 'LAST_MANAGER', 'Keep at least one active manager who can sign in.');
    }
    update('staff', s.id, row);
    if (!row.active || row.role !== s.role || row.pin_lookup) auth.endStaffSessions(s.id);
    return listStaff();
  });
  router.add('DELETE', '/admin/api/staff/:id', (ctx) => {
    admin(ctx);
    const s = exists('staff', ctx.params.id);
    if (s.role === 'manager') need(managersLeftWithout(s.id) > 0, 'LAST_MANAGER', 'Keep at least one active manager who can sign in.');
    db.run('UPDATE staff SET active = 0, pin_lookup = NULL WHERE id = ?', s.id); // history keeps the name
    auth.endStaffSessions(s.id);
    return listStaff();
  });

  // ---- devices
  router.add('GET', '/admin/api/devices', (ctx) => {
    admin(ctx);
    return listDevices();
  });
  router.add('POST', '/admin/api/pairing-codes', (ctx) => {
    admin(ctx);
    return auth.createPairingCode(ctx.body.role, ctx.body.name);
  });
  router.add('PUT', '/admin/api/devices/:id', (ctx) => {
    admin(ctx);
    const d = exists('devices', ctx.params.id);
    const name = text(ctx.body.name, 60);
    need(name, 'NAME', 'Give the device a name.');
    db.run('UPDATE devices SET name = ? WHERE id = ?', name, d.id);
    return listDevices();
  });
  router.add('DELETE', '/admin/api/devices/:id', (ctx) => {
    admin(ctx);
    const d = exists('devices', ctx.params.id);
    db.run('UPDATE devices SET revoked = 1 WHERE id = ?', d.id);
    db.run("DELETE FROM sessions WHERE device_id = ? AND kind = 'staff'", d.id);
    return listDevices();
  });

  // ---- settings
  router.add('GET', '/admin/api/settings', (ctx) => {
    admin(ctx);
    return db.settingsObject();
  });
  router.add('PUT', '/admin/api/settings', (ctx) => {
    admin(ctx);
    const b = ctx.body;
    const name = text(b.storeName, 60);
    const tax = Number(b.taxPct);
    const warn = int(b.warnMinutes);
    const late = int(b.lateMinutes);
    const pin = int(b.manualPinAbovePct);
    need(name, 'NAME', 'Enter the store name.');
    need(tax >= 0 && tax <= 30, 'TAX', 'Tax must be between 0 and 30%.');
    need(warn >= 1 && late > warn && late <= 120, 'TIMES', 'The late time must be longer than the warning time (both in minutes).');
    need(pin >= 0 && pin <= 100, 'PIN', 'The approval threshold must be from 0 to 100%.');
    db.tx(() => {
      db.setSetting('store_name', name);
      db.setSetting('tax_pct', tax);
      db.setSetting('warn_minutes', warn);
      db.setSetting('late_minutes', late);
      db.setSetting('manual_pin_above_pct', pin);
      db.bump('catalog_version');
    });
    return db.settingsObject();
  });

  // ---- reports
  router.add('GET', '/admin/api/reports/:name', (ctx) => {
    admin(ctx);
    const r = reports.report(ctx.params.name, ctx.query);
    if (ctx.query.format === 'csv') {
      sendText(ctx.res, 200, reports.toCsv(r.csv), 'text/csv; charset=utf-8', {
        'Content-Disposition': `attachment; filename="bunrun-${r.name}-${r.from}_${r.to}.csv"`,
      });
      return undefined;
    }
    const { csv, ...body } = r;
    return body;
  });
};
