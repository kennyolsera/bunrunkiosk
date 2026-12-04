'use strict';

const crypto = require('node:crypto');
const db = require('./db');
const auth = require('./auth');

// Demo menu, matching the Android app's original menu. Pictures are emoji because the demo has no photos.
const CATEGORIES = ['Burgers', 'Chicken', 'Sides', 'Drinks', 'Desserts', 'Breakfast'];

const GROUPS = [
  { name: 'Meal upgrade', options: [['Item only', 0], ['Make it a meal (+ fries & cola)', 20000], ['Large meal (+ large fries & cola)', 28000]] },
  { name: 'Side size', options: [['Regular', 0], ['Large', 5000]] },
  { name: 'Drink size', options: [['Small', 0], ['Medium', 3000], ['Large', 6000]] },
];

// [category index, picture, name, description, price, popular, option group index or null]
const PRODUCTS = [
  [0, '🍔', 'Classic Cheeseburger', 'Beef patty, cheddar, pickles, onion, ketchup and mustard', 25000, 1, 0],
  [0, '🍔', 'Double Beef Stack', 'Two beef patties, double cheese, house sauce, lettuce', 45000, 1, 0],
  [0, '🌶️', 'Spicy Chicken Burger', 'Crispy spicy chicken fillet, lettuce, chili mayo', 32000, 0, 0],
  [0, '🐟', 'Fish Fillet Burger', 'Golden fish fillet, tartar sauce, cheese', 30000, 0, 0],
  [0, '🥓', 'BBQ Bacon Burger', 'Beef patty, smoky beef bacon, onion rings, BBQ sauce', 48000, 0, 0],
  [1, '🍗', 'Crispy Chicken + Rice', 'One piece of crispy fried chicken with steamed rice', 22000, 1, 0],
  [1, '🍗', 'Chicken Bites (6 pcs)', 'Bite-sized chicken pieces with two dips', 28000, 0, 0],
  [1, '🔥', 'Hot Wings (4 pcs)', 'Spicy glazed chicken wings', 30000, 0, 0],
  [1, '🍛', 'Teriyaki Chicken Bowl', 'Grilled chicken, rice, egg, teriyaki sauce', 35000, 0, 0],
  [2, '🍟', 'French Fries', 'Crispy golden fries, lightly salted', 18000, 1, 1],
  [2, '🥔', 'Hash Brown', 'Crunchy potato hash brown', 12000, 0, null],
  [2, '🌽', 'Sweet Corn Cup', 'Buttered sweet corn', 15000, 0, null],
  [2, '🥗', 'Garden Salad', 'Fresh greens, tomato, cucumber, sesame dressing', 20000, 0, null],
  [3, '🥤', 'Cola', 'Ice-cold cola', 12000, 1, 2],
  [3, '🍋', 'Iced Lemon Tea', 'Freshly brewed tea with lemon', 14000, 0, 2],
  [3, '☕', 'Hot Coffee', 'Freshly brewed black coffee', 18000, 0, 2],
  [3, '🍊', 'Orange Juice', '100% orange juice', 16000, 0, 2],
  [3, '💧', 'Mineral Water', '600 ml bottled water', 8000, 0, null],
  [4, '🍦', 'Soft Serve Cone', 'Vanilla soft serve', 8000, 1, null],
  [4, '🍨', 'Choco Sundae', 'Soft serve with hot chocolate fudge', 15000, 0, null],
  [4, '🥧', 'Apple Pie', 'Warm pie with cinnamon apple filling', 14000, 0, null],
  [4, '🍪', 'Choco Chip Cookie', 'Freshly baked cookie', 10000, 0, null],
  [5, '🍳', 'Egg & Cheese Muffin', 'Toasted muffin, egg, cheese', 22000, 0, null],
  [5, '🥞', 'Pancakes (3 pcs)', 'Pancakes with butter and syrup', 25000, 0, null],
  [5, '🥣', 'Chicken Porridge', 'Rice porridge, shredded chicken, crackers', 20000, 0, null],
];

/** Fills an empty database with the demo menu, staff and promotions. Returns first-run credentials, or null. */
function seedIfEmpty() {
  const hasStaff = db.one('SELECT COUNT(*) AS n FROM staff').n > 0;
  if (hasStaff) return null;

  const password = crypto.randomBytes(6).toString('base64url');
  db.tx(() => {
    const catIds = CATEGORIES.map((name, i) =>
      Number(db.run('INSERT INTO categories(name, sort) VALUES (?, ?)', name, i).lastInsertRowid));
    const groupIds = GROUPS.map((g) => {
      const id = Number(db.run('INSERT INTO option_groups(name) VALUES (?)', g.name).lastInsertRowid);
      g.options.forEach(([label, extra], i) =>
        db.run('INSERT INTO options(group_id, label, extra, sort) VALUES (?, ?, ?, ?)', id, label, extra, i));
      return id;
    });
    PRODUCTS.forEach(([cat, pic, name, desc, price, popular, group], i) => {
      db.run(`INSERT INTO products(category_id, name, description, price, picture, option_group_id, popular, sort)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
        catIds[cat], name, desc, price, pic, group === null ? null : groupIds[group], popular, i);
    });

    const now = Date.now();
    db.run(`INSERT INTO staff(name, role, pin_lookup, email, password_hash, created_at)
            VALUES (?, 'manager', ?, ?, ?, ?)`,
      'Store manager', auth.pinLookup('9999'), 'manager@bunrun.local', auth.hashPassword(password), now);
    db.run(`INSERT INTO staff(name, role, pin_lookup, created_at) VALUES ('Cashier 1', 'cashier', ?, ?)`, auth.pinLookup('1111'), now);
    db.run(`INSERT INTO staff(name, role, pin_lookup, created_at) VALUES ('Kitchen 1', 'kitchen', ?, ?)`, auth.pinLookup('2222'), now);

    const drinks = catIds[3];
    const happy = Number(db.run(`INSERT INTO campaigns(name, type, value, days, start_time, end_time, banner)
      VALUES ('Happy hour drinks', 'PCT', 20, '12345', '15:00', '17:00', 'Happy hour: drinks 20% off, weekdays 15:00–17:00')`).lastInsertRowid);
    db.run('INSERT INTO campaign_targets(campaign_id, category_id) VALUES (?, ?)', happy, drinks);
    db.run(`INSERT INTO vouchers(code, type, value, min_spend, max_uses) VALUES ('WELCOME10', 'PCT', 10, 50000, 100)`);
  });

  return {
    email: 'manager@bunrun.local',
    password,
    pins: [
      { name: 'Store manager', role: 'manager', pin: '9999' },
      { name: 'Cashier 1', role: 'cashier', pin: '1111' },
      { name: 'Kitchen 1', role: 'kitchen', pin: '2222' },
    ],
  };
}

/** Gives the first active manager a new random password. */
function resetAdminPassword() {
  const m = db.one("SELECT id, email FROM staff WHERE role = 'manager' AND active = 1 AND email IS NOT NULL ORDER BY id LIMIT 1");
  if (!m) return null;
  const password = crypto.randomBytes(6).toString('base64url');
  db.run('UPDATE staff SET password_hash = ? WHERE id = ?', auth.hashPassword(password), m.id);
  db.run("DELETE FROM sessions WHERE staff_id = ? AND kind = 'admin'", m.id);
  return { email: m.email, password };
}

module.exports = { seedIfEmpty, resetAdminPassword };
