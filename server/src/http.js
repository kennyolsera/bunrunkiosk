'use strict';

const fs = require('node:fs');
const path = require('node:path');

class HttpError extends Error {
  constructor(status, code, message, extra) {
    super(message);
    this.status = status;
    this.code = code;
    this.extra = extra;
  }
}

function httpError(status, code, message, extra) {
  return new HttpError(status, code, message, extra);
}

const SECURITY_HEADERS = {
  'X-Content-Type-Options': 'nosniff',
  'X-Frame-Options': 'DENY',
  'Referrer-Policy': 'no-referrer',
};

function sendJson(res, status, body, headers = {}) {
  const data = Buffer.from(JSON.stringify(body));
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': data.length,
    'Cache-Control': 'no-store',
    ...SECURITY_HEADERS,
    ...headers,
  });
  res.end(data);
}

function sendText(res, status, text, type, headers = {}) {
  const data = Buffer.from(text);
  res.writeHead(status, { 'Content-Type': type, 'Content-Length': data.length, ...SECURITY_HEADERS, ...headers });
  res.end(data);
}

function sendError(res, err) {
  if (err instanceof HttpError) {
    sendJson(res, err.status, { error: err.code, message: err.message, ...(err.extra || {}) });
    return;
  }
  console.error(err);
  sendJson(res, 500, { error: 'SERVER_ERROR', message: 'Something went wrong on the store server.' });
}

function readJson(req, limit = 1_000_000) {
  return new Promise((resolve, reject) => {
    if (req.method === 'GET' || req.method === 'HEAD') return resolve({});
    const chunks = [];
    let size = 0;
    req.on('data', (c) => {
      size += c.length;
      if (size > limit) {
        reject(httpError(413, 'TOO_LARGE', 'Request is too large.'));
        req.destroy();
      } else chunks.push(c);
    });
    req.on('end', () => {
      if (!chunks.length) return resolve({});
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch {
        reject(httpError(400, 'BAD_JSON', 'Request body is not valid JSON.'));
      }
    });
    req.on('error', reject);
  });
}

function parseCookies(req) {
  const out = {};
  for (const part of String(req.headers.cookie || '').split(';')) {
    const i = part.indexOf('=');
    if (i > 0) out[part.slice(0, i).trim()] = decodeURIComponent(part.slice(i + 1).trim());
  }
  return out;
}

/** Minimal router: add('GET', '/api/orders/:id', handler). Handlers get (ctx) and return a body or call ctx.res. */
class Router {
  constructor() {
    this.routes = [];
  }

  add(method, pattern, handler) {
    const keys = [];
    const re = new RegExp('^' + pattern.replace(/:(\w+)/g, (_, k) => {
      keys.push(k);
      return '([^/]+)';
    }) + '$');
    this.routes.push({ method, re, keys, handler });
  }

  match(method, pathname) {
    for (const r of this.routes) {
      if (r.method !== method) continue;
      const m = r.re.exec(pathname);
      if (m) {
        const params = {};
        r.keys.forEach((k, i) => { params[k] = decodeURIComponent(m[i + 1]); });
        return { handler: r.handler, params };
      }
    }
    return null;
  }
}

const TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
};

/**
 * Simple in-memory lockout for guessable secrets (passwords, pairing codes).
 * After `max` failures from one key, further attempts are refused for `lockMs`.
 */
class Limiter {
  constructor(max, lockMs) {
    this.max = max;
    this.lockMs = lockMs;
    this.map = new Map();
  }

  check(key) {
    const e = this.map.get(key);
    if (e && e.until > Date.now()) {
      throw httpError(429, 'TOO_MANY_ATTEMPTS', `Too many wrong attempts. Try again in ${Math.ceil((e.until - Date.now()) / 1000)} s.`);
    }
  }

  fail(key) {
    const e = this.map.get(key) || { count: 0, until: 0 };
    e.count += 1;
    if (e.count >= this.max) {
      e.count = 0;
      e.until = Date.now() + this.lockMs;
    }
    this.map.set(key, e);
  }

  ok(key) {
    this.map.delete(key);
  }

  /** Runs fn; counts a failure if it throws an HttpError with one of the given statuses. */
  guard(key, fn, statuses = [400, 401]) {
    this.check(key);
    try {
      const r = fn();
      this.ok(key);
      return r;
    } catch (e) {
      if (e instanceof HttpError && statuses.includes(e.status)) this.fail(key);
      throw e;
    }
  }
}

function clientIp(req) {
  return String(req.socket.remoteAddress || 'unknown');
}

function serveStatic(res, root, rel) {
  const file = path.normalize(path.join(root, rel));
  if (file !== root && !file.startsWith(root + path.sep)) return false;
  let stat;
  try {
    stat = fs.statSync(file);
  } catch {
    return false;
  }
  if (!stat.isFile()) return false;
  const type = TYPES[path.extname(file)] || 'application/octet-stream';
  const headers = { 'Content-Type': type, 'Content-Length': stat.size, 'Cache-Control': 'no-cache', ...SECURITY_HEADERS };
  if (type.startsWith('text/html')) {
    headers['Content-Security-Policy'] = "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; connect-src 'self'; frame-ancestors 'none'";
  }
  res.writeHead(200, headers);
  fs.createReadStream(file).pipe(res);
  return true;
}

module.exports = { HttpError, httpError, sendJson, sendText, sendError, readJson, parseCookies, Router, serveStatic, Limiter, clientIp };
