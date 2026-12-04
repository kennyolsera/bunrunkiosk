'use strict';

/* Bun & Run backoffice. Zero-build single file: helpers, shell, then one function per screen. */

// ================================================================ helpers
function h(tag, attrs, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
    else if (k === 'value' && (tag === 'input' || tag === 'textarea' || tag === 'select')) el.value = v;
    else if (v === true) el.setAttribute(k, '');
    else el.setAttribute(k, v);
  }
  for (const kid of kids.flat(Infinity)) {
    if (kid == null || kid === false) continue;
    el.append(kid.nodeType ? kid : String(kid));
  }
  return el;
}

const state = { me: null, storeName: '', addresses: [], refresh: null };

async function api(method, path, body) {
  const res = await fetch('/admin/api' + path, {
    method,
    headers: body !== undefined ? { 'Content-Type': 'application/json' } : {},
    body: body !== undefined ? JSON.stringify(body) : undefined,
    credentials: 'same-origin',
  });
  const data = (res.headers.get('content-type') || '').includes('json') ? await res.json() : null;
  if (res.status === 401 && path !== '/login') {
    state.me = null;
    location.hash = '#/login';
  }
  if (!res.ok) {
    const err = new Error((data && data.message) || `Request failed (${res.status}).`);
    err.code = data && data.error;
    throw err;
  }
  return data;
}

const rp = (n) => 'Rp ' + Math.round(Number(n) || 0).toLocaleString('id-ID');
const pad = (n) => String(n).padStart(2, '0');
const isoDay = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const time = (ms) => (ms ? new Date(ms).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '–');
const dateTime = (ms) => (ms ? new Date(ms).toLocaleString([], { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : '–');
const niceDay = (iso) => new Date(`${iso}T00:00:00`).toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' });
const dur = (secs) => `${Math.floor(secs / 60)}:${pad(secs % 60)}`;
const ago = (ms) => {
  const m = Math.floor((Date.now() - ms) / 60000);
  if (m < 1) return 'just now';
  if (m < 60) return `${m} min ago`;
  return dateTime(ms);
};

const STATUS = {
  AWAITING_PAYMENT: ['Awaiting payment', 'amber'],
  PREPARING: ['In kitchen', 'blue'],
  READY: ['Ready', 'green'],
  COLLECTED: ['Collected', 'grey'],
  CANCELLED: ['Cancelled', 'red'],
};
const statusChip = (s) => h('span', { class: `chip ${STATUS[s][1]}` }, STATUS[s][0]);
const ROLE = { manager: 'Manager', cashier: 'Cashier', kitchen: 'Kitchen', kiosk: 'Kiosk', board: 'Order board' };
const DAYS = [['1', 'Mon'], ['2', 'Tue'], ['3', 'Wed'], ['4', 'Thu'], ['5', 'Fri'], ['6', 'Sat'], ['7', 'Sun']];

let noticeTimer;
function notice(message, isError) {
  const el = document.getElementById('notice');
  el.textContent = message;
  el.className = isError ? 'show error' : 'show';
  clearTimeout(noticeTimer);
  noticeTimer = setTimeout(() => { el.className = ''; }, isError ? 6000 : 3500);
}

function pageHead(title, sub, ...actions) {
  return h('div', { class: 'page-head' },
    h('div', null, h('h1', null, title), sub ? h('p', null, sub) : null),
    actions.length ? h('div', { class: 'actions' }, actions) : null);
}

/** cols: [{ label, value(row), num, class }] */
function table(cols, rows, { empty = 'Nothing here yet.', onRow, foot, rowClass } = {}) {
  return h('div', { class: 'table-wrap' }, h('table', null,
    h('thead', null, h('tr', null, cols.map((c) => h('th', { class: c.num ? 'num' : null, scope: 'col' }, c.label)))),
    h('tbody', null, rows.length
      ? rows.map((r) => h('tr', {
        class: [onRow ? 'clickable' : '', rowClass ? rowClass(r) : ''].join(' ').trim() || null,
        tabindex: onRow ? '0' : null,
        onclick: onRow ? () => onRow(r) : null,
        onkeydown: onRow ? (e) => { if (e.key === 'Enter') onRow(r); } : null,
      }, cols.map((c) => h('td', { class: [c.num ? 'num' : '', c.class || ''].join(' ').trim() || null }, c.value(r)))))
      : h('tr', null, h('td', { class: 'empty', colspan: String(cols.length) }, empty))),
    foot ? h('tfoot', null, h('tr', null, cols.map((c) => h('td', { class: c.num ? 'num' : null }, foot[c.key] ?? '')))) : null));
}

// ---------------------------------------------------------------- form bits
let uid = 0;
function field(label, control, hint) {
  const id = control.id || `f${++uid}`;
  control.id = id;
  return h('label', { class: 'field', for: id }, h('span', null, label), control, hint ? h('small', null, hint) : null);
}
const input = (name, value, attrs = {}) => h('input', { name, value: value ?? '', ...attrs });
const select = (name, options, value, attrs = {}) => h('select', { name, ...attrs },
  options.map(([v, label]) => h('option', { value: String(v), selected: String(v) === String(value ?? '') }, label)));
const check = (name, label, checked, attrs = {}) => h('label', { class: 'check' },
  h('input', { type: 'checkbox', name, checked: Boolean(checked), ...attrs }), label);

/** Modal form. onSubmit(form) may throw; the message is shown inside the dialog. */
function dialog(title, body, { submit = 'Save', onSubmit, wide, cancel = 'Cancel', danger } = {}) {
  const id = `d${++uid}`;
  const error = h('p', { class: 'form-error', role: 'alert' });
  const submitBtn = onSubmit ? h('button', { type: 'submit', class: danger ? 'danger' : 'primary' }, submit) : null;
  const form = h('form', { novalidate: true },
    h('h2', { id }, title), body, error,
    h('div', { class: 'dlg-actions' }, h('button', { type: 'button', onclick: () => dlg.close() }, onSubmit ? cancel : 'Close'), submitBtn));
  const dlg = h('dialog', { class: `dlg${wide ? ' wide' : ''}`, 'aria-labelledby': id }, form);
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (!onSubmit) return;
    error.textContent = '';
    submitBtn.disabled = true;
    try {
      const keepOpen = await onSubmit(form);
      if (!keepOpen) dlg.close();
    } catch (err) {
      error.textContent = err.message;
    } finally {
      submitBtn.disabled = false;
    }
  });
  dlg.addEventListener('close', () => dlg.remove());
  document.body.append(dlg);
  dlg.showModal();
  const first = form.querySelector('input:not([type=hidden]), select, textarea');
  if (first) first.focus();
  return { dlg, form, error };
}

function confirmDialog(title, message, confirmLabel, action) {
  dialog(title, h('p', null, message), { submit: confirmLabel, danger: true, onSubmit: action });
}

const val = (form, name) => (form.elements[name] ? form.elements[name].value.trim() : '');
const checked = (form, name) => Boolean(form.elements[name] && form.elements[name].checked);
const checkedValues = (form, name) => [...form.querySelectorAll(`input[name="${name}"]:checked`)].map((i) => i.value);

// ================================================================ shell + routing
const NAV = [
  ['Today', [['overview', 'Overview'], ['orders', 'Orders']]],
  ['Menu', [['products', 'Products'], ['categories', 'Categories'], ['options', 'Options']]],
  ['Promotions', [['campaigns', 'Campaigns'], ['vouchers', 'Vouchers']]],
  ['People and devices', [['staff', 'Staff'], ['devices', 'Devices']]],
  ['Reports', [['reports/sales', 'Sales'], ['reports/products', 'Products sold'], ['reports/payments', 'Payments'],
    ['reports/promotions', 'Promotions'], ['reports/staff', 'Staff'], ['reports/kitchen', 'Kitchen times'], ['reports/shifts', 'Shifts and cash']]],
  ['Store', [['settings', 'Settings']]],
];

const PAGES = {};
let shellEl;
let mainEl;
let menuBtn;

function closeNav() {
  document.body.classList.remove('nav-open');
  if (menuBtn) menuBtn.setAttribute('aria-expanded', 'false');
}

function buildShell() {
  menuBtn = h('button', {
    'aria-expanded': 'false', 'aria-controls': 'nav',
    onclick: () => {
      const open = document.body.classList.toggle('nav-open');
      menuBtn.setAttribute('aria-expanded', String(open));
      if (open) document.querySelector('#nav a').focus();
    },
  }, 'Menu');
  const nav = h('nav', { id: 'nav', 'aria-label': 'Backoffice' },
    h('div', { class: 'brand' }, h('strong', null, state.storeName), h('span', null, 'Backoffice')),
    NAV.map(([group, items]) => h('div', { class: 'nav-group' },
      h('h2', null, group),
      h('ul', null, items.map(([route, label]) => h('li', null,
        h('a', { href: `#/${route}`, 'data-route': route, onclick: closeNav }, label)))))),
    h('div', { class: 'nav-foot' },
      h('p', null, state.me.name),
      h('button', { class: 'link', onclick: logout }, 'Sign out')));
  mainEl = h('main', { id: 'main', tabindex: '-1' });
  shellEl = h('div', { class: 'shell' },
    h('div', { class: 'topbar' }, menuBtn, h('strong', null, state.storeName)), nav, mainEl);
  const app = document.getElementById('app');
  app.replaceChildren(shellEl);
}

document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape' && document.body.classList.contains('nav-open')) {
    closeNav();
    menuBtn.focus();
  }
});

async function logout() {
  await api('POST', '/logout', {}).catch(() => {});
  state.me = null;
  shellEl = null;
  location.hash = '#/login';
}

async function route() {
  clearTimeout(state.refresh);
  const path = (location.hash.replace(/^#\/?/, '') || 'overview').split('?')[0];
  if (path === 'login') return renderLogin();
  if (!state.me) {
    try {
      const me = await api('GET', '/me');
      state.me = me.staff;
      state.storeName = me.storeName;
      state.addresses = me.serverAddresses;
    } catch {
      return;
    }
  }
  if (!shellEl || !document.body.contains(shellEl)) buildShell();
  const [page, ...rest] = path.split('/');
  for (const a of shellEl.querySelectorAll('#nav a')) {
    if (a.dataset.route === path) a.setAttribute('aria-current', 'page');
    else a.removeAttribute('aria-current');
  }
  const render = PAGES[page] || PAGES.overview;
  mainEl.replaceChildren(h('p', { class: 'muted' }, 'Loading…'));
  try {
    await render(mainEl, rest);
  } catch (err) {
    mainEl.replaceChildren(h('div', { class: 'empty-state' }, h('strong', null, 'This page could not load.'), err.message));
  }
  mainEl.focus({ preventScroll: true });
}

window.addEventListener('hashchange', route);
window.addEventListener('DOMContentLoaded', route);

// ================================================================ login
function renderLogin() {
  shellEl = null;
  const error = h('p', { class: 'form-error', role: 'alert' });
  const form = h('form', { class: 'panel', novalidate: true },
    h('div', null, h('h1', null, 'Backoffice'), h('p', { class: 'muted' }, 'Sign in with your manager account.')),
    field('Email', input('email', '', { type: 'email', autocomplete: 'username', required: true })),
    field('Password', input('password', '', { type: 'password', autocomplete: 'current-password', required: true })),
    error,
    h('button', { type: 'submit', class: 'primary' }, 'Sign in'),
    h('p', { class: 'muted' }, 'Forgot the password? Run “node server.js --reset-admin” on the store laptop.'));
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    error.textContent = '';
    try {
      await api('POST', '/login', { email: val(form, 'email'), password: form.elements.password.value });
      state.me = null;
      location.hash = '#/overview';
      route();
    } catch (err) {
      error.textContent = err.message;
    }
  });
  document.getElementById('app').replaceChildren(h('div', { class: 'login' }, form));
  form.elements.email.focus();
}

// ================================================================ overview
PAGES.overview = async (main) => {
  const o = await api('GET', '/overview');
  const late = h('section', { class: 'panel' },
    h('h2', null, 'Late kitchen orders'),
    h('p', { class: 'sub' }, `Paid more than ${o.settings.lateMinutes} minutes ago and not ready yet.`),
    o.late.length
      ? h('ul', { class: 'rows' }, o.late.map((x) => h('li', null,
        h('span', null, h('strong', null, `Order ${x.number}`), ` · ${x.items} items`),
        h('span', { class: 'late' }, `${x.minutes} min`))))
      : h('p', { class: 'ok-line' }, `On time: ${o.counts.preparing} in the kitchen, none over ${o.settings.lateMinutes} minutes.`));

  const waiting = h('section', { class: 'panel' },
    h('h2', null, 'Waiting to pay at the counter'),
    h('p', { class: 'sub' }, 'Kiosk orders where the customer chose to pay at the counter.'),
    o.awaiting.length
      ? h('ul', { class: 'rows' }, o.awaiting.map((x) => h('li', null,
        h('span', null, h('strong', null, `Order ${x.number}`), ` · ${rp(x.total)}`),
        h('span', { class: x.minutes >= 10 ? 'late' : 'muted' }, `${x.minutes} min`))))
      : h('p', { class: 'muted' }, 'Nobody is waiting to pay.'));

  const tills = h('section', { class: 'panel' },
    h('h2', null, 'Open tills'),
    h('p', { class: 'sub' }, 'Cash that should be in each drawer right now.'),
    o.openShifts.length
      ? table([
        { label: 'Till', value: (s) => s.device },
        { label: 'Opened by', value: (s) => `${s.openedBy}, ${time(s.openedAt)}` },
        { label: 'Expected cash', num: true, value: (s) => rp(s.expectedCash) },
      ], o.openShifts)
      : h('p', { class: 'muted' }, 'No till has an open shift. Cashiers open one when they sign in.'));

  const today = h('section', { class: 'panel' },
    h('h2', null, 'Today so far'),
    h('p', { class: 'sub' }, h('a', { href: '#/reports/sales' }, 'Full sales report')),
    h('dl', { class: 'facts' },
      h('div', null, h('dt', null, 'Orders'), h('dd', null, String(o.today.orders))),
      h('div', null, h('dt', null, 'Net sales'), h('dd', null, rp(o.today.net))),
      h('div', null, h('dt', null, 'Average order'), h('dd', null, rp(o.today.averageOrder))),
      h('div', null, h('dt', null, 'Refunds'), h('dd', null, rp(o.today.refunds))),
      h('div', null, h('dt', null, 'Cancelled'), h('dd', null, String(o.today.cancelled)))));

  const devices = h('section', { class: 'panel' },
    h('h2', null, 'Devices'),
    o.devices.length
      ? h('ul', { class: 'rows' }, o.devices.map((d) => h('li', null,
        h('span', null, h('strong', null, d.name), ` · ${ROLE[d.role]}`),
        h('span', { class: d.online ? 'ok-line' : 'muted' }, d.online ? 'Connected' : d.lastSeen ? `Last seen ${ago(d.lastSeen)}` : 'Never connected'))))
      : h('p', { class: 'muted' }, 'No devices yet. ', h('a', { href: '#/devices' }, 'Pair the first one'), '.'));

  main.replaceChildren(
    pageHead('Overview', `Live store status, updated ${time(o.now)}.`),
    h('div', { class: 'grid-2' }, h('div', null, late, waiting), h('div', null, tills, today, devices)));
  state.refresh = setTimeout(() => { if (location.hash.replace(/^#\/?/, '') === 'overview' || !location.hash) route(); }, 15000);
};

// ================================================================ orders
function orderDetail(o) {
  const body = h('div', null,
    h('p', null, statusChip(o.status), ` ${o.source === 'KIOSK' ? 'Kiosk' : 'Counter'} · ${o.orderType} · placed ${dateTime(o.createdAt)}`,
      o.staffName ? ` · ${o.staffName}` : ''),
    h('p', { class: 'muted' }, [
      o.paidAt ? `Paid ${time(o.paidAt)}` : 'Not paid',
      o.readyAt ? `ready ${time(o.readyAt)}` : null,
      o.collectedAt ? `collected ${time(o.collectedAt)}` : null,
      o.cancelledAt ? `cancelled ${time(o.cancelledAt)}: ${o.cancelReason}` : null,
    ].filter(Boolean).join(' · ')),
    h('h3', null, 'Items'),
    table([
      { label: 'Qty', value: (l) => String(l.qty) },
      { label: 'Item', value: (l) => [l.name, l.option ? h('div', { class: 'muted' }, l.option) : null, l.campaignName ? h('div', { class: 'muted' }, l.campaignName) : null] },
      { label: 'Price', num: true, value: (l) => rp(l.unitPrice * l.qty) },
      { label: 'Discount', num: true, value: (l) => (l.lineDiscount ? `−${rp(l.lineDiscount)}` : '') },
      { label: 'Refunded', num: true, value: (l) => (l.refundedQty ? `${l.refundedQty}` : '') },
    ], o.lines),
    h('dl', { class: 'facts' },
      h('div', null, h('dt', null, 'Subtotal'), h('dd', null, rp(o.subtotal))),
      o.campaignDiscount ? h('div', null, h('dt', null, 'Campaigns'), h('dd', null, `−${rp(o.campaignDiscount)}`)) : null,
      o.voucherDiscount ? h('div', null, h('dt', null, `Voucher ${o.voucherCode}`), h('dd', null, `−${rp(o.voucherDiscount)}`)) : null,
      o.manualDiscount ? h('div', null, h('dt', null, `Discount: ${o.manualReason}`), h('dd', null, `−${rp(o.manualDiscount)}`)) : null,
      h('div', null, h('dt', null, 'Tax'), h('dd', null, rp(o.tax))),
      h('div', null, h('dt', null, 'Total'), h('dd', null, rp(o.total))),
      o.refunded ? h('div', null, h('dt', null, 'Refunded'), h('dd', null, rp(o.refunded))) : null),
    h('h3', null, 'Payments'),
    table([
      { label: 'Time', value: (p) => time(p.at) },
      { label: 'Type', value: (p) => (p.kind === 'REFUND' ? 'Refund' : 'Payment') },
      { label: 'Method', value: (p) => p.method },
      { label: 'Reference', value: (p) => p.ref || p.reason || '' },
      { label: 'Amount', num: true, value: (p) => (p.kind === 'REFUND' ? `−${rp(p.amount)}` : rp(p.amount)) },
    ], o.payments, { empty: 'No payments yet.' }));
  dialog(`Order ${o.number}`, body, { wide: true });
}

PAGES.orders = async (main) => {
  const q = new URLSearchParams(location.hash.split('?')[1] || '');
  const today = isoDay(new Date());
  const from = q.get('from') || today;
  const to = q.get('to') || from;
  const status = q.get('status') || '';
  const number = q.get('number') || '';
  const params = new URLSearchParams({ from, to });
  if (status) params.set('status', status);
  if (number) params.set('number', number);
  const data = await api('GET', `/orders?${params}`);

  const filters = h('form', { class: 'toolbar' },
    field('From', input('from', from, { type: 'date' })),
    field('To', input('to', to, { type: 'date' })),
    field('Status', select('status', [['', 'Any status'], ...Object.entries(STATUS).map(([k, v]) => [k, v[0]])], status)),
    field('Order number', input('number', number, { inputmode: 'numeric', size: '8' })),
    h('button', { type: 'submit' }, 'Show'));
  filters.addEventListener('submit', (e) => {
    e.preventDefault();
    const p = new URLSearchParams();
    for (const k of ['from', 'to', 'status', 'number']) if (val(filters, k)) p.set(k, val(filters, k));
    location.hash = `#/orders?${p}`;
  });

  main.replaceChildren(
    pageHead('Orders', `${data.orders.length} orders on ${data.from === data.to ? niceDay(data.from) : `${niceDay(data.from)} to ${niceDay(data.to)}`}. Select one for details.`),
    filters,
    table([
      { label: 'No.', value: (o) => h('strong', null, o.number) },
      { label: 'Time', value: (o) => time(o.createdAt) },
      { label: 'Channel', value: (o) => (o.source === 'KIOSK' ? 'Kiosk' : 'Counter') },
      { label: 'Type', value: (o) => o.orderType },
      { label: 'Items', num: true, value: (o) => String(o.lines.reduce((t, l) => t + l.qty, 0)) },
      { label: 'Paid by', value: (o) => [...new Set(o.payments.filter((p) => p.kind === 'PAYMENT').map((p) => p.method))].join(' + ') || '–' },
      { label: 'Total', num: true, value: (o) => rp(o.total) },
      { label: 'Status', value: (o) => statusChip(o.status) },
    ], data.orders, { onRow: orderDetail, empty: 'No orders match. Change the dates or status above.' }));
};

// ================================================================ menu: categories
PAGES.categories = async (main) => {
  const cats = await api('GET', '/categories');
  const edit = (c) => {
    const body = h('div', { class: 'form-grid' },
      h('div', { class: 'wide' }, field('Name', input('name', c ? c.name : '', { maxlength: '60' }))),
      field('Position', input('sort', c ? c.sort : cats.length, { type: 'number' }), 'Lower numbers show first.'),
      h('div', { class: 'field' }, h('span', null, 'Visibility'), check('active', 'Show on the menu', c ? c.active : true)));
    dialog(c ? `Edit ${c.name}` : 'New category', body, {
      onSubmit: async (f) => {
        const data = { name: val(f, 'name'), sort: val(f, 'sort'), active: checked(f, 'active') };
        await api(c ? 'PUT' : 'POST', c ? `/categories/${c.id}` : '/categories', data);
        notice('Category saved.');
        route();
      },
    });
  };
  main.replaceChildren(
    pageHead('Categories', 'Groups on the kiosk and cashier menus.', h('button', { class: 'primary', onclick: () => edit(null) }, 'Add category')),
    table([
      { label: 'Name', value: (c) => h('strong', null, c.name) },
      { label: 'Products', num: true, value: (c) => String(c.products) },
      { label: 'Position', num: true, value: (c) => String(c.sort) },
      { label: 'On menu', value: (c) => (c.active ? 'Shown' : 'Hidden') },
      {
        label: 'Actions', value: (c) => [h('button', { class: 'link', onclick: () => edit(c) }, 'Edit'),
          h('button', { class: 'link danger', onclick: () => confirmDialog(`Delete ${c.name}?`, 'This cannot be undone.', 'Delete', async () => {
            await api('DELETE', `/categories/${c.id}`);
            notice('Category deleted.');
            route();
          }) }, 'Delete')],
      },
    ], cats, { rowClass: (c) => (c.active ? '' : 'dim'), empty: 'No categories yet. Add one to start building the menu.' }));
};

// ================================================================ menu: options
PAGES.options = async (main) => {
  const groups = await api('GET', '/option-groups');
  const edit = (g) => {
    const rows = h('div', { class: 'form-grid' });
    const addRow = (o) => {
      const row = h('div', { class: 'wide form-grid' },
        input('opt_id', o ? o.id : '', { type: 'hidden' }),
        field('Option', input('opt_label', o ? o.label : '', { maxlength: '60' })),
        h('div', { class: 'actions' },
          field('Extra price (Rp)', input('opt_extra', o ? o.extra : 0, { type: 'number', min: '0', step: '500' })),
          h('button', { type: 'button', class: 'link danger', onclick: () => row.remove() }, 'Remove')));
      rows.append(row);
    };
    (g ? g.options : [{ label: 'Regular', extra: 0 }]).forEach(addRow);
    const body = h('div', null,
      field('Group name', input('name', g ? g.name : '', { maxlength: '60' }), 'For example “Drink size”. Products using this group ask the customer to pick one option.'),
      h('h3', null, 'Options'), h('p', { class: 'muted' }, 'The first option is the default.'), rows,
      h('button', { type: 'button', onclick: () => addRow(null) }, 'Add option'));
    dialog(g ? `Edit ${g.name}` : 'New option group', body, {
      wide: true,
      onSubmit: async (f) => {
        const ids = [...f.querySelectorAll('[name=opt_id]')];
        const options = ids.map((idEl, i) => ({
          id: idEl.value || null,
          label: f.querySelectorAll('[name=opt_label]')[i].value,
          extra: f.querySelectorAll('[name=opt_extra]')[i].value,
        }));
        await api(g ? 'PUT' : 'POST', g ? `/option-groups/${g.id}` : '/option-groups', { name: val(f, 'name'), options });
        notice('Options saved.');
        route();
      },
    });
  };
  main.replaceChildren(
    pageHead('Options', 'Sizes and meal upgrades that products can offer.', h('button', { class: 'primary', onclick: () => edit(null) }, 'Add option group')),
    groups.length ? groups.map((g) => h('section', { class: 'panel' },
      h('div', { class: 'page-head' },
        h('div', null, h('h2', null, g.name), h('p', null, `Used by ${g.products} product${g.products === 1 ? '' : 's'}.`)),
        h('div', { class: 'actions' },
          h('button', { class: 'link', onclick: () => edit(g) }, 'Edit'),
          h('button', { class: 'link danger', onclick: () => confirmDialog(`Delete ${g.name}?`, 'Products using it will no longer offer these options.', 'Delete', async () => {
            await api('DELETE', `/option-groups/${g.id}`);
            route();
          }) }, 'Delete'))),
      table([{ label: 'Option', value: (o) => o.label }, { label: 'Extra', num: true, value: (o) => (o.extra ? `+${rp(o.extra)}` : 'No extra') }], g.options)))
      : h('div', { class: 'empty-state' }, h('strong', null, 'No option groups yet.'), 'Add one to offer sizes or meal upgrades.'));
};

// ================================================================ menu: products
PAGES.products = async (main) => {
  const [products, cats, groups] = await Promise.all([api('GET', '/products'), api('GET', '/categories'), api('GET', '/option-groups')]);
  const q = new URLSearchParams(location.hash.split('?')[1] || '');
  const catFilter = q.get('category') || '';
  const shown = catFilter ? products.filter((p) => String(p.categoryId) === catFilter) : products;

  const save = async (p, data) => {
    await api(p ? 'PUT' : 'POST', p ? `/products/${p.id}` : '/products', data);
  };
  const toData = (p) => ({
    name: p.name, categoryId: p.categoryId, price: p.price, description: p.description, picture: p.picture,
    optionGroupId: p.optionGroupId, popular: p.popular, active: p.active, sort: p.sort,
  });

  const edit = (p) => {
    if (!cats.length) {
      notice('Add a category first.', true);
      return;
    }
    const body = h('div', { class: 'form-grid' },
      h('div', { class: 'wide' }, field('Name', input('name', p ? p.name : '', { maxlength: '80' }))),
      field('Category', select('categoryId', cats.map((c) => [c.id, c.name]), p ? p.categoryId : catFilter || cats[0].id)),
      field('Price (Rp)', input('price', p ? p.price : '', { type: 'number', min: '0', step: '500', inputmode: 'numeric' })),
      h('div', { class: 'wide' }, field('Description', h('textarea', { name: 'description', rows: '2', maxlength: '200', value: p ? p.description : '' }))),
      field('Options', select('optionGroupId', [['', 'No options'], ...groups.map((g) => [g.id, g.name])], p ? p.optionGroupId : '')),
      field('Picture', input('picture', p ? p.picture : '', { maxlength: '16' }), 'An emoji shown on the kiosk until real photos exist.'),
      field('Position', input('sort', p ? p.sort : products.length, { type: 'number' }), 'Lower numbers show first.'),
      h('div', { class: 'field' }, h('span', null, 'Visibility'),
        check('active', 'Show on the menu', p ? p.active : true),
        check('popular', 'Include in the kiosk “Popular” tab', p ? p.popular : false)));
    dialog(p ? `Edit ${p.name}` : 'New product', body, {
      wide: true,
      onSubmit: async (f) => {
        await save(p, {
          name: val(f, 'name'), categoryId: val(f, 'categoryId'), price: val(f, 'price'), description: val(f, 'description'),
          picture: val(f, 'picture'), optionGroupId: val(f, 'optionGroupId') || null, popular: checked(f, 'popular'),
          active: checked(f, 'active'), sort: val(f, 'sort'),
        });
        notice('Product saved. Devices update within a few seconds.');
        route();
      },
    });
  };

  const filter = select('category', [['', 'All categories'], ...cats.map((c) => [c.id, c.name])], catFilter, {
    onchange: (e) => { location.hash = e.target.value ? `#/products?category=${e.target.value}` : '#/products'; },
  });

  main.replaceChildren(
    pageHead('Products', 'Prices and availability on every kiosk and till.', h('button', { class: 'primary', onclick: () => edit(null) }, 'Add product')),
    h('div', { class: 'toolbar' }, field('Category', filter)),
    table([
      { label: 'Product', value: (p) => [h('strong', null, `${p.picture ? p.picture + ' ' : ''}${p.name}`), p.description ? h('div', { class: 'muted' }, p.description) : null] },
      { label: 'Category', value: (p) => p.category },
      { label: 'Price', num: true, value: (p) => rp(p.price) },
      { label: 'Options', value: (p) => p.optionGroup || '–' },
      {
        label: 'On menu', value: (p) => h('input', {
          type: 'checkbox', checked: Boolean(p.active), 'aria-label': `Show ${p.name} on the menu`,
          onclick: (e) => e.stopPropagation(),
          onchange: async (e) => {
            try {
              await save(p, { ...toData(p), active: e.target.checked });
              p.active = e.target.checked ? 1 : 0;
              e.target.closest('tr').classList.toggle('dim', !p.active);
              notice(`${p.name} is ${p.active ? 'back on' : 'off'} the menu.`);
            } catch (err) {
              e.target.checked = !e.target.checked;
              notice(err.message, true);
            }
          },
        }),
      },
      {
        label: 'Actions', value: (p) => [h('button', { class: 'link', onclick: () => edit(p) }, 'Edit'),
          h('button', { class: 'link danger', onclick: () => confirmDialog(`Delete ${p.name}?`, 'Past orders keep their item names. To pause a product, untick “On menu” instead.', 'Delete', async () => {
            await api('DELETE', `/products/${p.id}`);
            notice('Product deleted.');
            route();
          }) }, 'Delete')],
      },
    ], shown, { rowClass: (p) => (p.active ? '' : 'dim'), empty: 'No products in this category yet.' }));
};

// ================================================================ promotions: campaigns
function campaignRule(c) {
  if (c.type === 'PCT') return `${c.value}% off`;
  if (c.type === 'AMOUNT') return `${rp(c.value)} off each`;
  return `Buy ${c.buyQty}, get ${c.getQty} free`;
}

function campaignSchedule(c) {
  const days = c.days === '1234567' ? 'Every day' : c.days === '12345' ? 'Weekdays' : c.days === '67' ? 'Weekends'
    : DAYS.filter(([d]) => c.days.includes(d)).map(([, n]) => n).join(', ');
  const hours = c.startTime || c.endTime ? ` ${c.startTime || '00:00'}–${c.endTime || '24:00'}` : '';
  const dates = c.startsOn || c.endsOn ? ` · ${c.startsOn || 'now'} to ${c.endsOn || 'no end'}` : '';
  return days + hours + dates;
}

PAGES.campaigns = async (main) => {
  const [camps, cats, products] = await Promise.all([api('GET', '/campaigns'), api('GET', '/categories'), api('GET', '/products')]);
  const targetNames = (c) => [
    ...cats.filter((x) => c.categoryIds.includes(x.id)).map((x) => `All ${x.name.toLowerCase()}`),
    ...products.filter((x) => c.productIds.includes(x.id)).map((x) => x.name),
  ].join(', ');

  const edit = (c) => {
    const valueField = field('Percentage off', input('value', c && c.type !== 'BXGY' ? c.value : '', { type: 'number', min: '1' }));
    const bxgy = h('div', { class: 'form-grid' },
      field('Customer buys', input('buyQty', c ? c.buyQty || 2 : 2, { type: 'number', min: '1' })),
      field('and gets free', input('getQty', c ? c.getQty || 1 : 1, { type: 'number', min: '1' })));
    const typeSel = select('type', [['PCT', 'Percentage off'], ['AMOUNT', 'Amount off each item'], ['BXGY', 'Buy some, get some free']], c ? c.type : 'PCT');
    const syncType = () => {
      const t = typeSel.value;
      valueField.hidden = t === 'BXGY';
      bxgy.hidden = t !== 'BXGY';
      valueField.querySelector('span').textContent = t === 'PCT' ? 'Percentage off' : 'Amount off each item (Rp)';
    };
    typeSel.addEventListener('change', syncType);
    const productBox = h('div', { class: 'scroll-box' }, cats.map((cat) => [
      h('h4', null, cat.name),
      h('div', { class: 'choice-list' }, products.filter((p) => p.categoryId === cat.id).map((p) =>
        check('productIds', p.name, c && c.productIds.includes(p.id), { value: String(p.id) }))),
    ]));
    const body = h('div', { class: 'form-grid' },
      h('div', { class: 'wide' }, field('Name', input('name', c ? c.name : '', { maxlength: '80' }), 'Shown on receipts and reports.')),
      field('Discount', typeSel), h('div', null, valueField, bxgy),
      h('fieldset', { class: 'wide' }, h('legend', null, 'Applies to whole categories'),
        h('div', { class: 'choice-list' }, cats.map((cat) => check('categoryIds', cat.name, c && c.categoryIds.includes(cat.id), { value: String(cat.id) })))),
      h('div', { class: 'wide field' }, h('span', null, 'Or to these products'), productBox),
      h('fieldset', { class: 'wide' }, h('legend', null, 'Days'),
        h('div', { class: 'choice-list' }, DAYS.map(([d, n]) => check('days', n, c ? c.days.includes(d) : true, { value: d })))),
      field('From time', input('startTime', c ? c.startTime : '', { type: 'time' }), 'Leave both times empty for all day.'),
      field('Until time', input('endTime', c ? c.endTime : '', { type: 'time' })),
      field('Start date', input('startsOn', c ? c.startsOn : '', { type: 'date' }), 'Optional.'),
      field('End date', input('endsOn', c ? c.endsOn : '', { type: 'date' }), 'Optional. The campaign stops after this day.'),
      h('div', { class: 'wide' }, field('Kiosk banner', input('banner', c ? c.banner : '', { maxlength: '120' }), 'One line shown at the top of the kiosk menu while the campaign runs.')),
      h('div', { class: 'wide' }, check('active', 'Campaign is switched on', c ? c.active : true)));
    syncType();
    dialog(c ? `Edit ${c.name}` : 'New campaign', body, {
      wide: true,
      onSubmit: async (f) => {
        await api(c ? 'PUT' : 'POST', c ? `/campaigns/${c.id}` : '/campaigns', {
          name: val(f, 'name'), type: val(f, 'type'), value: val(f, 'value'), buyQty: val(f, 'buyQty'), getQty: val(f, 'getQty'),
          categoryIds: checkedValues(f, 'categoryIds'), productIds: checkedValues(f, 'productIds'),
          days: checkedValues(f, 'days').join(''), startTime: val(f, 'startTime'), endTime: val(f, 'endTime'),
          startsOn: val(f, 'startsOn'), endsOn: val(f, 'endsOn'), banner: val(f, 'banner'), active: checked(f, 'active'),
        });
        notice('Campaign saved.');
        route();
      },
    });
  };

  main.replaceChildren(
    pageHead('Campaigns', 'Automatic discounts on chosen products, on a schedule. Each item gets the single best campaign.',
      h('button', { class: 'primary', onclick: () => edit(null) }, 'Add campaign')),
    table([
      { label: 'Campaign', value: (c) => [h('strong', null, c.name), c.banner ? h('div', { class: 'muted' }, c.banner) : null] },
      { label: 'Discount', value: campaignRule },
      { label: 'Applies to', value: targetNames },
      { label: 'When', value: campaignSchedule },
      { label: 'Status', value: (c) => (!c.active ? h('span', { class: 'chip grey' }, 'Off') : c.liveNow ? h('span', { class: 'chip green' }, 'Running now') : h('span', { class: 'chip amber' }, 'Waiting for schedule')) },
      {
        label: 'Actions', value: (c) => [h('button', { class: 'link', onclick: () => edit(c) }, 'Edit'),
          h('button', { class: 'link danger', onclick: () => confirmDialog(`Delete ${c.name}?`, 'Reports keep the discounts already given.', 'Delete', async () => {
            await api('DELETE', `/campaigns/${c.id}`);
            route();
          }) }, 'Delete')],
      },
    ], camps, { empty: 'No campaigns yet. Add one for a happy hour or a weekend deal.' }));
};

// ================================================================ promotions: vouchers
PAGES.vouchers = async (main) => {
  const vouchers = await api('GET', '/vouchers');
  const edit = (v) => {
    const body = h('div', { class: 'form-grid' },
      field('Code', input('code', v ? v.code : '', { maxlength: '32', autocapitalize: 'characters' }), 'Customers type this at the kiosk or tell the cashier.'),
      field('Discount', select('type', [['PCT', 'Percentage off the order'], ['AMOUNT', 'Amount off the order']], v ? v.type : 'PCT')),
      field('Value', input('value', v ? v.value : '', { type: 'number', min: '1' }), 'Percent, or rupiah for amount off.'),
      field('Minimum spend (Rp)', input('minSpend', v ? v.minSpend : 0, { type: 'number', min: '0', step: '1000' })),
      field('Usage limit', input('maxUses', v ? v.maxUses ?? '' : '', { type: 'number', min: '1' }), 'Empty for no limit.'),
      h('div'),
      field('Valid from', input('validFrom', v ? v.validFrom : '', { type: 'date' }), 'Optional.'),
      field('Valid until', input('validTo', v ? v.validTo : '', { type: 'date' }), 'Optional.'),
      h('div', { class: 'wide' }, check('active', 'Voucher can be used', v ? v.active : true)));
    dialog(v ? `Edit ${v.code}` : 'New voucher', body, {
      onSubmit: async (f) => {
        await api(v ? 'PUT' : 'POST', v ? `/vouchers/${v.id}` : '/vouchers', {
          code: val(f, 'code'), type: val(f, 'type'), value: val(f, 'value'), minSpend: val(f, 'minSpend'),
          maxUses: val(f, 'maxUses'), validFrom: val(f, 'validFrom'), validTo: val(f, 'validTo'), active: checked(f, 'active'),
        });
        notice('Voucher saved.');
        route();
      },
    });
  };
  const today = isoDay(new Date());
  const status = (v) => {
    if (!v.active) return h('span', { class: 'chip grey' }, 'Off');
    if (v.validTo && v.validTo < today) return h('span', { class: 'chip grey' }, 'Expired');
    if (v.maxUses != null && v.usedCount >= v.maxUses) return h('span', { class: 'chip grey' }, 'Used up');
    if (v.validFrom && v.validFrom > today) return h('span', { class: 'chip amber' }, 'Not started');
    return h('span', { class: 'chip green' }, 'Usable');
  };
  main.replaceChildren(
    pageHead('Vouchers', 'Codes for a discount on the whole order. One voucher per order; a cashier discount replaces it.',
      h('button', { class: 'primary', onclick: () => edit(null) }, 'Add voucher')),
    table([
      { label: 'Code', value: (v) => h('strong', null, v.code) },
      { label: 'Discount', value: (v) => (v.type === 'PCT' ? `${v.value}% off` : `${rp(v.value)} off`) },
      { label: 'Minimum spend', num: true, value: (v) => (v.minSpend ? rp(v.minSpend) : 'None') },
      { label: 'Used', num: true, value: (v) => (v.maxUses != null ? `${v.usedCount} of ${v.maxUses}` : String(v.usedCount)) },
      { label: 'Valid', value: (v) => (v.validFrom || v.validTo ? `${v.validFrom || 'now'} to ${v.validTo || 'no end'}` : 'Always') },
      { label: 'Status', value: status },
      {
        label: 'Actions', value: (v) => [h('button', { class: 'link', onclick: () => edit(v) }, 'Edit'),
          h('button', { class: 'link danger', onclick: () => confirmDialog(`Delete ${v.code}?`, 'If it was already used, it is switched off instead so reports stay complete.', 'Delete', async () => {
            await api('DELETE', `/vouchers/${v.id}`);
            route();
          }) }, 'Delete')],
      },
    ], vouchers, { empty: 'No vouchers yet.' }));
};

// ================================================================ people: staff
PAGES.staff = async (main) => {
  const staff = await api('GET', '/staff');
  const edit = (s) => {
    const role = select('role', [['cashier', 'Cashier'], ['kitchen', 'Kitchen'], ['manager', 'Manager']], s ? s.role : 'cashier');
    const managerBits = h('div', { class: 'wide form-grid' },
      field('Email', input('email', s ? s.email : '', { type: 'email', autocomplete: 'off' }), 'Used to sign in to this backoffice.'),
      field('Password', input('password', '', { type: 'password', autocomplete: 'new-password' }), s && s.role === 'manager' ? 'Leave empty to keep the current password.' : 'At least 8 characters.'));
    const sync = () => { managerBits.hidden = role.value !== 'manager'; };
    role.addEventListener('change', sync);
    const body = h('div', { class: 'form-grid' },
      h('div', { class: 'wide' }, field('Name', input('name', s ? s.name : '', { maxlength: '60' }), 'Shown on receipts, the till and reports.')),
      field('Role', role, 'Cashiers use the till, kitchen staff the kitchen screen, managers everything.'),
      field('PIN', input('pin', '', { inputmode: 'numeric', maxlength: '4', autocomplete: 'off' }), s ? 'Four digits. Leave empty to keep the current PIN.' : 'Four digits, unique per person.'),
      managerBits,
      h('div', { class: 'wide' }, check('active', 'Can sign in', s ? s.active : true)));
    sync();
    dialog(s ? `Edit ${s.name}` : 'New staff member', body, {
      onSubmit: async (f) => {
        await api(s ? 'PUT' : 'POST', s ? `/staff/${s.id}` : '/staff', {
          name: val(f, 'name'), role: val(f, 'role'), pin: val(f, 'pin'), email: val(f, 'email'),
          password: f.elements.password.value, active: checked(f, 'active'),
        });
        notice('Staff saved.');
        route();
      },
    });
  };
  main.replaceChildren(
    pageHead('Staff', 'Who can use the till, the kitchen screen and this backoffice.', h('button', { class: 'primary', onclick: () => edit(null) }, 'Add staff member')),
    table([
      { label: 'Name', value: (s) => h('strong', null, s.name) },
      { label: 'Role', value: (s) => ROLE[s.role] },
      { label: 'Signs in with', value: (s) => (s.role === 'manager' ? `PIN on devices, ${s.email} here` : 'PIN on devices') },
      { label: 'Status', value: (s) => (s.active ? h('span', { class: 'chip green' }, 'Active') : h('span', { class: 'chip grey' }, 'Deactivated')) },
      {
        label: 'Actions', value: (s) => [h('button', { class: 'link', onclick: () => edit(s) }, 'Edit'),
          s.active ? h('button', { class: 'link danger', onclick: () => confirmDialog(`Deactivate ${s.name}?`, 'They are signed out everywhere and their PIN stops working. Their name stays on past orders.', 'Deactivate', async () => {
            await api('DELETE', `/staff/${s.id}`);
            notice(`${s.name} deactivated.`);
            route();
          }) }, 'Deactivate') : null],
      },
    ], staff, { rowClass: (s) => (s.active ? '' : 'dim') }));
};

// ================================================================ people: devices
PAGES.devices = async (main) => {
  const devices = await api('GET', '/devices');
  const pair = () => {
    const body = h('div', { class: 'form-grid' },
      field('This device will be', select('role', [['kiosk', 'Kiosk'], ['cashier', 'Cashier till'], ['kitchen', 'Kitchen screen'], ['board', 'Order board']], 'kiosk')),
      field('Name', input('name', '', { maxlength: '60', placeholder: 'e.g. Kiosk by the door' })));
    const d = dialog('Pair a device', body, {
      submit: 'Create pairing code',
      onSubmit: async (f) => {
        const code = await api('POST', '/pairing-codes', { role: val(f, 'role'), name: val(f, 'name') });
        const left = h('span');
        const tick = () => {
          const s = Math.max(0, Math.round((code.expiresAt - Date.now()) / 1000));
          left.textContent = s ? `Expires in ${dur(s)}.` : 'Expired. Create a new code.';
          if (!s) clearInterval(timer);
        };
        const timer = setInterval(tick, 1000);
        tick();
        d.dlg.addEventListener('close', () => { clearInterval(timer); route(); });
        const parts = [
          h('h2', null, `Pair “${code.name}”`),
          h('p', null, 'On the tablet, open the app and enter:'),
          h('dl', { class: 'facts' },
            h('div', null, h('dt', null, 'Server address'), h('dd', null, state.addresses[0] || location.host)),
            h('div', null, h('dt', null, 'Pairing code'), h('dd', { class: 'pair-code' }, code.code))),
          state.addresses.length > 1 ? h('p', { class: 'muted' }, `If that address does not work, try: ${state.addresses.slice(1).join(', ')}`) : null,
          h('p', { class: 'muted' }, left, ' The code works once.'),
          h('div', { class: 'dlg-actions' }, h('button', { type: 'button', class: 'primary', onclick: () => d.dlg.close() }, 'Done')),
        ];
        f.replaceChildren(...parts.filter(Boolean));
        return true;
      },
    });
  };
  const rename = (dev) => dialog(`Rename ${dev.name}`, field('Name', input('name', dev.name, { maxlength: '60' })), {
    onSubmit: async (f) => {
      await api('PUT', `/devices/${dev.id}`, { name: val(f, 'name') });
      route();
    },
  });
  main.replaceChildren(
    pageHead('Devices', 'Tablets and screens connected to this store server.', h('button', { class: 'primary', onclick: pair }, 'Pair a device')),
    table([
      { label: 'Name', value: (d) => h('strong', null, d.name) },
      { label: 'Role', value: (d) => ROLE[d.role] },
      { label: 'Connection', value: (d) => (d.online ? h('span', { class: 'ok-line' }, 'Connected') : d.lastSeen ? `Last seen ${ago(d.lastSeen)}` : 'Never connected') },
      { label: 'Paired', value: (d) => dateTime(d.pairedAt) },
      {
        label: 'Actions', value: (d) => [h('button', { class: 'link', onclick: () => rename(d) }, 'Rename'),
          h('button', { class: 'link danger', onclick: () => confirmDialog(`Unpair ${d.name}?`, 'The device stops working until it is paired again with a new code.', 'Unpair', async () => {
            await api('DELETE', `/devices/${d.id}`);
            route();
          }) }, 'Unpair')],
      },
    ], devices, { empty: 'No devices yet. Pair a kiosk, a till, a kitchen screen and an order board.' }));
};

// ================================================================ settings
PAGES.settings = async (main) => {
  const s = await api('GET', '/settings');
  const form = h('form', { class: 'panel form-grid', novalidate: true },
    h('div', { class: 'wide' }, field('Store name', input('storeName', s.storeName, { maxlength: '60' }), 'Shown on devices, receipts and the order board.')),
    field('Tax (%)', input('taxPct', s.taxPct, { type: 'number', min: '0', max: '30', step: '0.5' }), 'Added to every order after discounts.'),
    field('Manager PIN needed for cashier discounts above (%)', input('manualPinAbovePct', s.manualPinAbovePct, { type: 'number', min: '0', max: '100' })),
    field('Kitchen warning after (minutes)', input('warnMinutes', s.warnMinutes, { type: 'number', min: '1' }), 'Ticket turns amber.'),
    field('Kitchen late after (minutes)', input('lateMinutes', s.lateMinutes, { type: 'number', min: '2' }), 'Ticket turns red and the order counts as late in reports.'),
    h('p', { class: 'form-error wide', role: 'alert' }),
    h('div', { class: 'wide actions' }, h('button', { type: 'submit', class: 'primary' }, 'Save settings')));
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const err = form.querySelector('.form-error');
    err.textContent = '';
    try {
      const saved = await api('PUT', '/settings', {
        storeName: val(form, 'storeName'), taxPct: val(form, 'taxPct'), manualPinAbovePct: val(form, 'manualPinAbovePct'),
        warnMinutes: val(form, 'warnMinutes'), lateMinutes: val(form, 'lateMinutes'),
      });
      state.storeName = saved.storeName;
      shellEl.querySelector('.brand strong').textContent = saved.storeName;
      notice('Settings saved. Devices update within a few seconds.');
    } catch (e2) {
      err.textContent = e2.message;
    }
  });
  main.replaceChildren(pageHead('Settings', 'Store-wide rules used by every device.'), form);
};

// ================================================================ reports
const REPORTS = [['sales', 'Sales'], ['products', 'Products sold'], ['payments', 'Payments'], ['promotions', 'Promotions'], ['staff', 'Staff'], ['kitchen', 'Kitchen times'], ['shifts', 'Shifts and cash']];

function presets() {
  const d = new Date();
  const day = (offset) => {
    const x = new Date(d);
    x.setDate(x.getDate() + offset);
    return isoDay(x);
  };
  return [
    ['Today', day(0), day(0)],
    ['Yesterday', day(-1), day(-1)],
    ['Last 7 days', day(-6), day(0)],
    ['This month', isoDay(new Date(d.getFullYear(), d.getMonth(), 1)), day(0)],
  ];
}

const hourLabel = (h0) => `${pad(h0)}:00`;
function sizedBar(value, max) {
  const fill = h('i');
  fill.style.width = `${max ? Math.max(2, (value / max) * 100) : 0}%`; // CSSOM, allowed by the page CSP
  return h('div', { class: 'bar', 'aria-hidden': 'true' }, fill);
}

const REPORT_VIEWS = {
  sales: (r) => {
    const t = r.totals;
    const maxHour = Math.max(0, ...r.byHour.map((x) => x.orders));
    return [
      h('section', { class: 'panel' }, h('dl', { class: 'facts' },
        h('div', null, h('dt', null, 'Orders'), h('dd', null, String(t.orders))),
        h('div', null, h('dt', null, 'Before discounts'), h('dd', null, rp(t.gross))),
        h('div', null, h('dt', null, 'Discounts'), h('dd', null, `−${rp(t.discounts)}`)),
        h('div', null, h('dt', null, 'Tax'), h('dd', null, rp(t.tax))),
        h('div', null, h('dt', null, 'Refunds'), h('dd', null, `−${rp(t.refunds)}`)),
        h('div', null, h('dt', null, 'Net sales'), h('dd', null, rp(t.net))),
        h('div', null, h('dt', null, 'Average order'), h('dd', null, rp(t.averageOrder))))),
      h('div', { class: 'grid-2' },
        h('section', { class: 'panel' }, h('h2', null, 'When are we busiest?'), h('p', { class: 'sub' }, 'Orders by hour of the day.'),
          table([
            { label: 'Hour', value: (x) => hourLabel(x.hour) },
            { label: 'Orders', num: true, value: (x) => String(x.orders) },
            { label: '', value: (x) => sizedBar(x.orders, maxHour) },
            { label: 'Net', num: true, value: (x) => rp(x.net) },
          ], r.byHour, { empty: 'No sales in this period.' })),
        h('div', null,
          h('section', { class: 'panel' }, h('h2', null, 'Kiosk or counter?'),
            table([{ label: 'Channel', value: (x) => (x.channel === 'KIOSK' ? 'Kiosk' : 'Counter') }, { label: 'Orders', num: true, value: (x) => String(x.orders) }, { label: 'Net', num: true, value: (x) => rp(x.net) }], r.byChannel, { empty: 'No sales.' })),
          h('section', { class: 'panel' }, h('h2', null, 'Eat in or take away?'),
            table([{ label: 'Type', value: (x) => x.orderType }, { label: 'Orders', num: true, value: (x) => String(x.orders) }, { label: 'Net', num: true, value: (x) => rp(x.net) }], r.byType, { empty: 'No sales.' })))),
      h('section', { class: 'panel' }, h('h2', null, 'By day'),
        table([
          { label: 'Day', value: (x) => niceDay(x.day) },
          { label: 'Orders', num: true, value: (x) => String(x.orders) },
          { label: 'Before discounts', num: true, value: (x) => rp(x.gross) },
          { label: 'Discounts', num: true, value: (x) => rp(x.discounts) },
          { label: 'Tax', num: true, value: (x) => rp(x.tax) },
          { label: 'Refunds', num: true, value: (x) => rp(x.refunds) },
          { label: 'Net', num: true, value: (x) => rp(x.net) },
        ], r.byDay, { empty: 'No sales in this period.' })),
    ];
  },
  products: (r) => [
    h('div', { class: 'grid-2' },
      h('section', { class: 'panel' }, h('h2', null, 'What sells best?'), h('p', { class: 'sub' }, 'Quantity after refunds; revenue after campaign discounts, before tax.'),
        table([
          { label: 'Product', value: (x) => [h('strong', null, x.product), h('div', { class: 'muted' }, x.category)] },
          { label: 'Sold', num: true, value: (x) => String(x.quantity) },
          { label: 'Revenue', num: true, value: (x) => rp(x.revenue) },
          { label: 'Share', num: true, value: (x) => `${x.share}%` },
        ], r.rows, { empty: 'Nothing sold in this period.' })),
      h('div', null,
        h('section', { class: 'panel' }, h('h2', null, 'By category'),
          table([{ label: 'Category', value: (x) => x.category }, { label: 'Sold', num: true, value: (x) => String(x.quantity) }, { label: 'Revenue', num: true, value: (x) => rp(x.revenue) }, { label: 'Share', num: true, value: (x) => `${x.share}%` }], r.categories, { empty: 'Nothing sold.' })),
        h('section', { class: 'panel' }, h('h2', null, 'Not sold in this period'),
          r.unsold.length ? h('ul', { class: 'rows' }, r.unsold.map((u) => h('li', null, h('span', null, u.name), h('span', { class: 'muted' }, u.category))))
            : h('p', { class: 'muted' }, 'Every product on the menu sold at least once.')))),
  ],
  payments: (r) => [
    h('section', { class: 'panel' }, h('h2', null, 'Money in by payment method'),
      table([
        { label: 'Method', value: (x) => x.method },
        { label: 'Payments', num: true, value: (x) => String(x.payments) },
        { label: 'Taken', num: true, value: (x) => rp(x.paid) },
        { label: 'Refunds', num: true, value: (x) => (x.refundCount ? `${x.refundCount} · ${rp(x.refunded)}` : '–') },
        { label: 'Net', num: true, value: (x) => rp(x.net) },
      ], r.byMethod, { empty: 'No payments in this period.' })),
    h('div', { class: 'grid-2' },
      h('section', { class: 'panel' }, h('h2', null, 'Payments that did not go through'), h('p', { class: 'sub' }, 'Declined, expired or cancelled on the card reader, QRIS or e-wallet.'),
        table([
          { label: 'Method', value: (x) => x.method },
          { label: 'Outcome', value: (x) => ({ DECLINED: 'Declined', TIMEOUT: 'Timed out', CANCELLED: 'Cancelled' })[x.outcome] },
          { label: 'Attempts', num: true, value: (x) => String(x.attempts) },
          { label: 'Amount', num: true, value: (x) => rp(x.amount) },
        ], r.failed, { empty: 'Every payment attempt went through.' })),
      h('section', { class: 'panel' }, h('h2', null, 'Cancelled orders'),
        h('dl', { class: 'facts' },
          h('div', null, h('dt', null, 'Orders'), h('dd', null, String(r.cancelled.orders))),
          h('div', null, h('dt', null, 'Order value'), h('dd', null, rp(r.cancelled.value)))))),
  ],
  promotions: (r) => [
    h('div', { class: 'grid-2' },
      h('section', { class: 'panel' }, h('h2', null, 'Campaigns'),
        table([{ label: 'Campaign', value: (x) => x.campaign }, { label: 'Orders', num: true, value: (x) => String(x.orders) }, { label: 'Discount given', num: true, value: (x) => rp(x.discount) }], r.campaigns, { empty: 'No campaign discounts in this period.' })),
      h('section', { class: 'panel' }, h('h2', null, 'Vouchers'),
        table([{ label: 'Code', value: (x) => x.voucher }, { label: 'Orders', num: true, value: (x) => String(x.orders) }, { label: 'Discount given', num: true, value: (x) => rp(x.discount) }], r.vouchers, { empty: 'No vouchers used in this period.' }))),
    h('section', { class: 'panel' }, h('h2', null, 'Cashier discounts'), h('p', { class: 'sub' }, 'Every manual discount, who gave it and why.'),
      table([
        { label: 'Order', value: (x) => x.number },
        { label: 'Time', value: (x) => dateTime(x.at) },
        { label: 'Cashier', value: (x) => x.cashier || '–' },
        { label: 'Approved by', value: (x) => x.approvedBy || 'Not needed' },
        { label: 'Reason', value: (x) => x.reason },
        { label: 'Discount', num: true, value: (x) => rp(x.discount) },
      ], r.manual, { empty: 'No cashier discounts in this period.' })),
  ],
  staff: (r) => [
    h('section', { class: 'panel' }, h('h2', null, 'Counter staff'), h('p', { class: 'sub' }, 'Orders taken at the till. Kiosk orders have no cashier.'),
      table([
        { label: 'Name', value: (x) => h('strong', null, x.name) },
        { label: 'Role', value: (x) => ROLE[x.role] },
        { label: 'Orders', num: true, value: (x) => String(x.orders) },
        { label: 'Net sales', num: true, value: (x) => rp(x.sales) },
        { label: 'Cancels', num: true, value: (x) => String(x.cancels) },
        { label: 'Refunds', num: true, value: (x) => rp(x.refunds) },
        { label: 'Discounts given', num: true, value: (x) => (x.manualDiscounts ? `${x.manualDiscounts} · ${rp(x.manualDiscountValue)}` : '–') },
      ], r.rows, { empty: 'No counter activity in this period.' })),
  ],
  kitchen: (r) => [
    h('section', { class: 'panel' }, h('dl', { class: 'facts' },
      h('div', null, h('dt', null, 'Orders bumped'), h('dd', null, String(r.orders))),
      h('div', null, h('dt', null, 'Average time'), h('dd', null, dur(r.averagePrepSeconds))),
      h('div', null, h('dt', null, '9 in 10 orders within'), h('dd', null, dur(r.p90PrepSeconds))),
      h('div', null, h('dt', null, `Late (over ${r.lateMinutes} min)`), h('dd', { class: r.late.length ? 'late' : null }, String(r.late.length))))),
    h('div', { class: 'grid-2' },
      h('section', { class: 'panel' }, h('h2', null, 'When does the kitchen fall behind?'), h('p', { class: 'sub' }, 'Time from payment to bump, by hour.'),
        table([
          { label: 'Hour', value: (x) => hourLabel(x.hour) },
          { label: 'Orders', num: true, value: (x) => String(x.orders) },
          { label: 'Average', num: true, value: (x) => dur(x.averagePrepSeconds) },
          { label: 'Late', num: true, value: (x) => (x.late ? h('span', { class: 'late' }, String(x.late)) : '0') },
        ], r.byHour, { empty: 'No orders were bumped in this period.' })),
      h('section', { class: 'panel' }, h('h2', null, 'Late orders'),
        table([{ label: 'Order', value: (x) => x.number }, { label: 'Ready at', value: (x) => dateTime(x.readyAt) }, { label: 'Took', num: true, value: (x) => dur(x.prepSeconds) }], r.late, { empty: 'No late orders.' }))),
  ],
  shifts: (r) => {
    const diff = (s) => {
      if (s.difference == null) return h('span', { class: 'muted' }, 'Still open');
      if (s.difference === 0) return h('span', { class: 'diff-ok' }, 'Exact');
      return h('span', { class: s.difference < 0 ? 'diff-short' : 'diff-over' }, `${s.difference < 0 ? 'Short' : 'Over'} ${rp(Math.abs(s.difference))}`);
    };
    return [h('section', { class: 'panel' }, h('h2', null, 'Did every drawer balance?'),
      h('p', { class: 'sub' }, 'Expected cash = opening float + cash sales − cash refunds + cash in − cash out.'),
      table([
        { label: 'Till', value: (s) => [h('strong', null, s.device), h('div', { class: 'muted' }, `${s.openedBy}, ${dateTime(s.openedAt)}${s.closedAt ? ` to ${time(s.closedAt)}` : ''}`)] },
        { label: 'Float', num: true, value: (s) => rp(s.openingFloat) },
        { label: 'Cash sales', num: true, value: (s) => rp(s.cashSales) },
        { label: 'Cash refunds', num: true, value: (s) => rp(s.cashRefunds) },
        { label: 'In / out', num: true, value: (s) => `+${rp(s.cashIn)} / −${rp(s.cashOut)}` },
        { label: 'Expected', num: true, value: (s) => rp(s.expectedCash) },
        { label: 'Counted', num: true, value: (s) => (s.countedCash == null ? '–' : rp(s.countedCash)) },
        { label: 'Result', value: diff },
      ], r.rows, { empty: 'No shifts were opened in this period.' }))];
  },
};

PAGES.reports = async (main, rest) => {
  const name = REPORT_VIEWS[rest[0]] ? rest[0] : 'sales';
  const q = new URLSearchParams(location.hash.split('?')[1] || '');
  const today = isoDay(new Date());
  const from = q.get('from') || today;
  const to = q.get('to') || from;
  const r = await api('GET', `/reports/${name}?from=${from}&to=${to}`);

  const go = (f, t) => { location.hash = `#/reports/${name}?from=${f}&to=${t}`; };
  const rangeForm = h('form', { class: 'toolbar' },
    presets().map(([label, f, t]) => h('button', { type: 'button', 'aria-pressed': String(f === from && t === to), class: f === from && t === to ? 'primary' : null, onclick: () => go(f, t) }, label)),
    field('From', input('from', from, { type: 'date' })),
    field('To', input('to', to, { type: 'date' })),
    h('button', { type: 'submit' }, 'Show'),
    h('a', { class: 'btn', href: `/admin/api/reports/${name}?from=${from}&to=${to}&format=csv`, download: '' }, 'Download CSV'));
  rangeForm.addEventListener('submit', (e) => {
    e.preventDefault();
    go(val(rangeForm, 'from'), val(rangeForm, 'to') || val(rangeForm, 'from'));
  });

  const label = REPORTS.find(([k]) => k === name)[1];
  main.replaceChildren(
    pageHead(label, r.from === r.to ? niceDay(r.from) : `${niceDay(r.from)} to ${niceDay(r.to)}`),
    h('nav', { class: 'tabs', 'aria-label': 'Reports' }, REPORTS.map(([k, l]) =>
      h('a', { href: `#/reports/${k}?from=${from}&to=${to}`, 'aria-current': k === name ? 'page' : null }, l))),
    rangeForm,
    ...REPORT_VIEWS[name](r));
};
