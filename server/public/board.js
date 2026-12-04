'use strict';

const NEW_FOR_MS = 60_000;
const NOTE = 'Your number moves to "Ready to collect" when your food is waiting at the counter.';
const $ = (id) => document.getElementById(id);

function fill(list, items, emptyText) {
  list.replaceChildren();
  if (!items.length) {
    const li = document.createElement('li');
    li.className = 'empty';
    li.textContent = emptyText;
    list.append(li);
    return;
  }
  for (const item of items) {
    const li = document.createElement('li');
    li.textContent = item.number;
    if (item.isNew) li.classList.add('new');
    list.append(li);
  }
}

async function tick() {
  try {
    const res = await fetch('/api/board', { cache: 'no-store' });
    if (!res.ok) throw new Error(res.statusText);
    const b = await res.json();
    $('store').textContent = `${b.storeName}: order status`;
    document.title = `${b.storeName} order status`;
    fill($('ready'), b.ready.slice().reverse().map((r) => ({ number: r.number, isNew: b.serverTime - r.readyAt < NEW_FOR_MS })), 'Nothing waiting');
    fill($('preparing'), b.preparing.map((n) => ({ number: n })), 'No orders in the kitchen');
    $('note').textContent = NOTE;
    $('note').classList.remove('offline');
  } catch {
    $('note').textContent = 'Cannot reach the store server. Numbers may be out of date.';
    $('note').classList.add('offline');
  }
  $('clock').textContent = new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

tick();
setInterval(tick, 2000);
