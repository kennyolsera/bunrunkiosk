'use strict';

/*
 * Pricing engine (ADR-002). Pure functions: no database access.
 *
 * Rounding rules: each line's campaign discount is rounded to whole rupiah, the order-level discount
 * (voucher or manual) is rounded once, and tax is rounded once on the final taxable amount.
 */

const pad = (n) => String(n).padStart(2, '0');
const localDay = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const localTime = (d) => `${pad(d.getHours())}:${pad(d.getMinutes())}`;
const isoWeekday = (d) => (d.getDay() === 0 ? 7 : d.getDay()); // 1 = Monday … 7 = Sunday

const rp = (n) => 'Rp ' + Math.round(n).toLocaleString('id-ID');

function campaignActive(c, now) {
  if (!c.active) return false;
  const day = localDay(now);
  if (c.starts_on && day < c.starts_on) return false;
  if (c.ends_on && day > c.ends_on) return false;
  if (!String(c.days || '').includes(String(isoWeekday(now)))) return false;
  const t = localTime(now);
  const { start_time: from, end_time: to } = c;
  if (from && to) {
    if (from <= to) {
      if (t < from || t >= to) return false;
    } else if (t < from && t >= to) {
      return false; // window crosses midnight, e.g. 22:00–02:00
    }
  } else if (from && t < from) {
    return false;
  } else if (to && t >= to) {
    return false;
  }
  return true;
}

function campaignTargets(c, product) {
  return (c.targets || []).some((t) =>
    (t.product_id != null && t.product_id === product.id) ||
    (t.category_id != null && t.category_id === product.category_id));
}

function campaignValue(c, unit, qty) {
  switch (c.type) {
    case 'PCT':
      return Math.round((unit * qty * Math.min(Math.max(c.value, 0), 100)) / 100);
    case 'AMOUNT':
      return Math.min(Math.max(c.value, 0), unit) * qty;
    case 'BXGY': {
      if (c.buy_qty < 1 || c.get_qty < 1) return 0;
      return Math.floor(qty / (c.buy_qty + c.get_qty)) * c.get_qty * unit;
    }
    default:
      return 0;
  }
}

function describeCampaign(c) {
  if (c.type === 'PCT') return `${c.value}% off`;
  if (c.type === 'AMOUNT') return `${rp(c.value)} off`;
  return `Buy ${c.buy_qty} get ${c.get_qty} free`;
}

function voucherProblem(v, base, now) {
  if (!v || !v.active) return 'Voucher code not found.';
  const day = localDay(now);
  if (v.valid_from && day < v.valid_from) return 'This voucher is not valid yet.';
  if (v.valid_to && day > v.valid_to) return 'This voucher has expired.';
  if (v.max_uses != null && v.used_count >= v.max_uses) return 'This voucher has been fully used.';
  if (base < v.min_spend) return `Spend at least ${rp(v.min_spend)} to use this voucher.`;
  return null;
}

/**
 * @param {object} p
 * @param {Array<{productId:number, optionId?:number|null, qty:number}>} p.cart
 * @param {Map<number, object>} p.products  id -> { id, category_id, name, price, picture, active, options: Map }
 * @param {Array<object>} p.campaigns        rows with .targets
 * @param {object|null} p.voucher            voucher row matching voucherCode, or null
 * @param {string} [p.voucherCode]
 * @param {{type:'PCT'|'AMOUNT', value:number, reason?:string}} [p.manual]
 * @param {{taxPct:number, manualPinAbovePct:number}} p.settings
 * @param {Date} p.now
 */
function priceCart(p) {
  const errors = [];
  const now = p.now || new Date();
  const active = (p.campaigns || []).filter((c) => campaignActive(c, now));

  const lines = [];
  for (const [i, item] of (p.cart || []).entries()) {
    const product = p.products.get(Number(item.productId));
    const qty = Number(item.qty);
    if (!product || !product.active) {
      errors.push(`Line ${i + 1}: this product is no longer on the menu.`);
      continue;
    }
    if (!Number.isInteger(qty) || qty < 1 || qty > 99) {
      errors.push(`Line ${i + 1}: quantity must be between 1 and 99.`);
      continue;
    }
    let option = null;
    if (product.options && product.options.size) {
      option = item.optionId != null ? product.options.get(Number(item.optionId)) : product.options.values().next().value;
      if (!option) {
        errors.push(`Line ${i + 1}: that option is not available for ${product.name}.`);
        continue;
      }
    }
    const unit = product.price + (option ? option.extra : 0);
    let best = null;
    let bestValue = 0;
    for (const c of active) {
      if (!campaignTargets(c, product)) continue;
      const v = Math.min(campaignValue(c, unit, qty), unit * qty);
      if (v > bestValue) {
        best = c;
        bestValue = v;
      }
    }
    lines.push({
      productId: product.id,
      optionId: option ? option.id : null,
      categoryId: product.category_id,
      name: product.name,
      optionLabel: option ? option.label : null,
      picture: product.picture || '',
      unitPrice: unit,
      qty,
      lineTotal: unit * qty,
      lineDiscount: bestValue,
      campaignId: best ? best.id : null,
      campaignName: best ? best.name : null,
    });
  }

  const subtotal = lines.reduce((s, l) => s + l.lineTotal, 0);
  const campaignDiscount = lines.reduce((s, l) => s + l.lineDiscount, 0);
  const afterCampaign = subtotal - campaignDiscount;

  const voucherCode = String(p.voucherCode || '').trim().toUpperCase();
  const voucher = { code: voucherCode || null, applied: false, discount: 0, message: null, id: null };
  const manualIn = p.manual && p.manual.type ? p.manual : null;
  const manual = manualIn ? { type: manualIn.type, value: Number(manualIn.value), reason: String(manualIn.reason || '').trim(), discount: 0, pct: 0, needsApproval: false } : null;

  let orderDiscount = 0;
  if (manual) {
    if (!['PCT', 'AMOUNT'].includes(manual.type) || !(manual.value > 0) || (manual.type === 'PCT' && manual.value > 100)) {
      errors.push('Manual discount must be a percentage from 1 to 100 or a positive amount.');
    } else if (!manual.reason) {
      errors.push('Give a reason for the manual discount.');
    } else {
      manual.discount = manual.type === 'PCT'
        ? Math.round((afterCampaign * manual.value) / 100)
        : Math.min(Math.round(manual.value), afterCampaign);
      manual.pct = afterCampaign > 0 ? (manual.discount / afterCampaign) * 100 : 0;
      manual.needsApproval = manual.pct > p.settings.manualPinAbovePct;
      orderDiscount = manual.discount;
    }
    if (voucherCode) voucher.message = 'Not applied: a manual discount replaces vouchers.';
  } else if (voucherCode) {
    const problem = voucherProblem(p.voucher, afterCampaign, now);
    if (problem) {
      voucher.message = problem;
    } else {
      const v = p.voucher;
      voucher.discount = v.type === 'PCT' ? Math.round((afterCampaign * v.value) / 100) : Math.min(v.value, afterCampaign);
      voucher.applied = true;
      voucher.id = v.id;
      voucher.message = v.type === 'PCT' ? `${v.value}% off your order` : `${rp(v.value)} off your order`;
      orderDiscount = voucher.discount;
    }
  }

  const taxable = afterCampaign - orderDiscount;
  const tax = Math.round((taxable * p.settings.taxPct) / 100);
  return {
    lines,
    subtotal,
    campaignDiscount,
    voucher,
    manual,
    orderDiscount,
    taxable,
    taxPct: p.settings.taxPct,
    tax,
    total: taxable + tax,
    errors,
  };
}

module.exports = { priceCart, campaignActive, campaignValue, describeCampaign, localDay, localTime };
