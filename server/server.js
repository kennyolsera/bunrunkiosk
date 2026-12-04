'use strict';

const http = require('node:http');
const os = require('node:os');
const path = require('node:path');
const db = require('./src/db');
const seed = require('./src/seed');
const { Router, sendJson, sendError, readJson, serveStatic, httpError } = require('./src/http');

const PUBLIC = path.join(__dirname, 'public');

function buildRouter() {
  const router = new Router();
  require('./src/api-device')(router);
  require('./src/api-admin')(router);
  return router;
}

function lanAddresses() {
  const out = [];
  for (const list of Object.values(os.networkInterfaces())) {
    for (const a of list || []) {
      if (a.family === 'IPv4' && !a.internal) out.push(a.address);
    }
  }
  return out;
}

function createServer() {
  const router = buildRouter();
  return http.createServer(async (req, res) => {
    const url = new URL(req.url, 'http://localhost');
    const pathname = url.pathname;
    try {
      if (pathname.startsWith('/api/') || pathname.startsWith('/admin/api/')) {
        const hit = router.match(req.method, pathname);
        if (!hit) throw httpError(404, 'NOT_FOUND', 'No such endpoint.');
        // Admin writes must be JSON: a cross-site form cannot send that without a CORS preflight.
        if (pathname.startsWith('/admin/api/') && (req.method === 'POST' || req.method === 'PUT') &&
            !String(req.headers['content-type'] || '').startsWith('application/json')) {
          throw httpError(415, 'JSON_ONLY', 'Send JSON.');
        }
        const cookies = [];
        const ctx = {
          req,
          res,
          params: hit.params,
          query: Object.fromEntries(url.searchParams),
          body: await readJson(req),
          setCookie: (c) => cookies.push(c),
        };
        const body = await hit.handler(ctx);
        if (body !== undefined) sendJson(res, 200, body, cookies.length ? { 'Set-Cookie': cookies } : {});
        return;
      }
      if (req.method !== 'GET' && req.method !== 'HEAD') throw httpError(405, 'METHOD', 'Method not allowed.');
      if (pathname === '/') {
        res.writeHead(302, { Location: '/admin/' });
        res.end();
        return;
      }
      if (pathname === '/admin' || pathname === '/admin/') {
        if (serveStatic(res, path.join(PUBLIC, 'admin'), 'index.html')) return;
      } else if (pathname.startsWith('/admin/')) {
        if (serveStatic(res, path.join(PUBLIC, 'admin'), pathname.slice('/admin/'.length))) return;
      } else if (pathname === '/board' || pathname === '/board/') {
        if (serveStatic(res, PUBLIC, 'board.html')) return;
      } else if (serveStatic(res, PUBLIC, pathname.slice(1))) {
        return;
      }
      throw httpError(404, 'NOT_FOUND', 'Page not found.');
    } catch (err) {
      if (!res.headersSent) sendError(res, err);
      else res.end();
    }
  });
}

function main() {
  const args = process.argv.slice(2);
  const arg = (name, fallback) => {
    const i = args.indexOf(name);
    return i >= 0 && args[i + 1] ? args[i + 1] : fallback;
  };
  const port = Number(arg('--port', process.env.PORT || 8080));
  const file = arg('--db', process.env.BUNRUN_DB || path.join(__dirname, 'data', 'bunrun.db'));

  db.open(file);
  const first = seed.seedIfEmpty();

  if (args.includes('--reset-admin')) {
    const r = seed.resetAdminPassword();
    console.log(r ? `New backoffice password for ${r.email}: ${r.password}` : 'No manager with an email was found.');
    return;
  }

  createServer().listen(port, () => {
    const ips = lanAddresses();
    const line = '-'.repeat(64);
    console.log(line);
    console.log(` ${db.setting('store_name')} store server is running (database: ${file})`);
    console.log('');
    console.log(` Backoffice:   http://localhost:${port}/admin/`);
    for (const ip of ips) console.log(`               http://${ip}:${port}/admin/`);
    console.log(` TV board:     http://${ips[0] || 'localhost'}:${port}/board`);
    console.log(` Server address for Android devices: ${ips[0] || 'this-laptop-ip'}:${port}`);
    if (first) {
      console.log('');
      console.log(' First run: demo data created. Change these in the backoffice (Staff).');
      console.log(`   Backoffice sign-in: ${first.email} / ${first.password}`);
      for (const p of first.pins) console.log(`   PIN ${p.pin}  ${p.name} (${p.role})`);
    }
    console.log(line);
  });
}

if (require.main === module) main();

module.exports = { createServer };
