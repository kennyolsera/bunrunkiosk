'use strict';

const crypto = require('node:crypto');
const db = require('./db');
const { httpError } = require('./http');

const ADMIN_TTL = 12 * 60 * 60 * 1000;
const STAFF_TTL = 12 * 60 * 60 * 1000;
const PAIRING_TTL = 10 * 60 * 1000;
const PIN_RE = /^\d{4}$/;

function sha256(s) {
  return crypto.createHash('sha256').update(s).digest('hex');
}

function newToken() {
  return crypto.randomBytes(32).toString('hex');
}

function hashPassword(password) {
  const salt = crypto.randomBytes(16);
  const hash = crypto.scryptSync(password, salt, 32);
  return `scrypt$${salt.toString('hex')}$${hash.toString('hex')}`;
}

function verifyPassword(password, stored) {
  if (!stored || typeof password !== 'string') return false;
  const [, salt, hash] = stored.split('$');
  const calc = crypto.scryptSync(password, Buffer.from(salt, 'hex'), 32);
  return crypto.timingSafeEqual(calc, Buffer.from(hash, 'hex'));
}

/** Deterministic, keyed PIN hash: lets us find staff by PIN with one indexed query and keep PINs unique. */
function pinLookup(pin) {
  return crypto.createHmac('sha256', db.setting('hmac_secret')).update(`pin:${pin}`).digest('hex');
}

function validPin(pin) {
  return typeof pin === 'string' && PIN_RE.test(pin);
}

// ---------------------------------------------------------------- sessions
function createSession(kind, staffId, deviceId) {
  const token = newToken();
  const ttl = kind === 'admin' ? ADMIN_TTL : STAFF_TTL;
  db.run('INSERT INTO sessions(token_hash, kind, staff_id, device_id, expires_at) VALUES (?, ?, ?, ?, ?)',
    sha256(token), kind, staffId, deviceId ?? null, Date.now() + ttl);
  return token;
}

function sessionStaff(token, kind) {
  if (!token) return null;
  return db.one(`SELECT s.id, s.name, s.role, s.email, x.device_id AS deviceId
                 FROM sessions x JOIN staff s ON s.id = x.staff_id
                 WHERE x.token_hash = ? AND x.kind = ? AND x.expires_at > ? AND s.active = 1`,
    sha256(token), kind, Date.now()) || null;
}

function endSession(token) {
  if (token) db.run('DELETE FROM sessions WHERE token_hash = ?', sha256(token));
}

function endStaffSessions(staffId) {
  db.run('DELETE FROM sessions WHERE staff_id = ?', staffId);
}

// ---------------------------------------------------------------- admin login
function adminLogin(email, password) {
  const s = db.one("SELECT * FROM staff WHERE email = ? AND role = 'manager' AND active = 1",
    String(email || '').trim().toLowerCase());
  if (!s || !verifyPassword(password, s.password_hash)) throw httpError(401, 'BAD_LOGIN', 'Email or password is incorrect.');
  return { token: createSession('admin', s.id, null), staff: { id: s.id, name: s.name, email: s.email } };
}

// ---------------------------------------------------------------- devices
function createPairingCode(role, name) {
  if (!['kiosk', 'cashier', 'kitchen', 'board'].includes(role)) throw httpError(400, 'BAD_ROLE', 'Choose a device role.');
  const label = String(name || '').trim() || `${role[0].toUpperCase()}${role.slice(1)} device`;
  db.run('DELETE FROM pairing_codes WHERE expires_at < ?', Date.now());
  let code;
  do {
    code = String(crypto.randomInt(0, 1_000_000)).padStart(6, '0');
  } while (db.one('SELECT 1 FROM pairing_codes WHERE code = ?', code));
  const expiresAt = Date.now() + PAIRING_TTL;
  db.run('INSERT INTO pairing_codes(code, role, name, expires_at) VALUES (?, ?, ?, ?)', code, role, label, expiresAt);
  return { code, role, name: label, expiresAt };
}

function pairDevice(code) {
  const pc = db.one('SELECT * FROM pairing_codes WHERE code = ? AND expires_at > ?', String(code || '').trim(), Date.now());
  if (!pc) throw httpError(400, 'BAD_CODE', 'That pairing code is wrong or has expired. Create a new one in the backoffice.');
  const token = newToken();
  const now = Date.now();
  const id = db.tx(() => {
    db.run('DELETE FROM pairing_codes WHERE code = ?', pc.code);
    return Number(db.run('INSERT INTO devices(name, role, token_hash, paired_at, last_seen) VALUES (?, ?, ?, ?, ?)',
      pc.name, pc.role, sha256(token), now, now).lastInsertRowid);
  });
  return { token, device: { id, name: pc.name, role: pc.role } };
}

const lastSeenWrites = new Map();

function deviceByToken(token) {
  if (!token) return null;
  const d = db.one('SELECT id, name, role FROM devices WHERE token_hash = ? AND revoked = 0', sha256(token));
  if (d) {
    const now = Date.now();
    if ((lastSeenWrites.get(d.id) || 0) < now - 30_000) {
      lastSeenWrites.set(d.id, now);
      db.run('UPDATE devices SET last_seen = ? WHERE id = ?', now, d.id);
    }
  }
  return d || null;
}

// ---------------------------------------------------------------- PINs on devices
const pinFailures = new Map(); // deviceId -> { count, lockedUntil }

function checkPinLock(deviceId) {
  const f = pinFailures.get(deviceId);
  if (f && f.lockedUntil > Date.now()) {
    const secs = Math.ceil((f.lockedUntil - Date.now()) / 1000);
    throw httpError(429, 'PIN_LOCKED', `Too many wrong PINs. Try again in ${secs} s.`);
  }
}

function recordPinResult(deviceId, ok) {
  if (ok) {
    pinFailures.delete(deviceId);
    return;
  }
  const f = pinFailures.get(deviceId) || { count: 0, lockedUntil: 0 };
  f.count += 1;
  if (f.count >= 5) {
    f.count = 0;
    f.lockedUntil = Date.now() + 30_000;
  }
  pinFailures.set(deviceId, f);
}

function staffByPin(pin, deviceId) {
  checkPinLock(deviceId);
  const s = validPin(pin) ? db.one('SELECT id, name, role FROM staff WHERE pin_lookup = ? AND active = 1', pinLookup(pin)) : null;
  recordPinResult(deviceId, !!s);
  return s || null;
}

/** Staff PIN sign-in on a cashier or kitchen device. Managers may use either. */
function staffLogin(device, pin) {
  if (device.role !== 'cashier' && device.role !== 'kitchen') throw httpError(403, 'NO_STAFF_LOGIN', 'This device does not use staff sign-in.');
  const s = staffByPin(pin, device.id);
  if (!s) throw httpError(401, 'BAD_PIN', 'Wrong PIN.');
  if (s.role !== 'manager' && s.role !== device.role) {
    throw httpError(403, 'WRONG_ROLE', `${s.name} is ${s.role} staff and cannot sign in on a ${device.role} device.`);
  }
  return { token: createSession('staff', s.id, device.id), staff: s };
}

/** Checks a manager approval PIN. Returns the manager, or throws. */
function requireManagerPin(pin, deviceId) {
  if (!pin) throw httpError(403, 'APPROVAL_REQUIRED', 'A manager PIN is needed for this.');
  const s = staffByPin(String(pin), deviceId ?? 0);
  if (!s || s.role !== 'manager') throw httpError(403, 'BAD_APPROVAL', 'That is not a manager PIN.');
  return s;
}

module.exports = {
  sha256, hashPassword, verifyPassword, pinLookup, validPin,
  createSession, sessionStaff, endSession, endStaffSessions, adminLogin,
  createPairingCode, pairDevice, deviceByToken, staffLogin, requireManagerPin,
};
