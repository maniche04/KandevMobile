import http from 'node:http';
import { createReadStream } from 'node:fs';
import { realpath, stat } from 'node:fs/promises';
import { createHash } from 'node:crypto';
import { homedir } from 'node:os';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

/**
 * Read-only workspace file downloads for Forge. Kandev's own file RPC caps reads at 10 MB and sends
 * them as one WebSocket frame; this streams any size with Range resume.
 *
 * - GET/HEAD only. No listings, no writes.
 * - A request is admitted exactly when Kandev would admit the same credentials (probe, briefly cached).
 * - Every path is resolved through symlinks and must land inside a configured root.
 * - Session-relative paths use the session's workspace folder from Kandev's database, opened read-only.
 *   If that lookup fails (for example after a schema change) the request fails closed.
 */
export const PREFIX = '/forge-files/v1/';
const MARKER = { 'X-Forge-Files': '1' };

export function expandHome(value, home = homedir()) {
  return value === '~' ? home : value.startsWith('~/') ? path.join(home, value.slice(2)) : value;
}

/** Resolve a requested path to a real file inside one of the roots, or null. */
export async function resolveFile(requested, workspace, roots) {
  if (!requested || requested.length > 4096 || requested.includes('\0')) return null;
  const expanded = expandHome(requested);
  let candidate;
  if (path.isAbsolute(expanded)) candidate = expanded;
  else if (workspace && path.isAbsolute(workspace)) candidate = path.join(workspace, expanded);
  else return null;
  let real;
  try { real = await realpath(candidate); } catch { return null; }
  if (!roots.some(root => real === root || real.startsWith(root + path.sep))) return null;
  let info;
  try { info = await stat(real); } catch { return null; }
  return info.isFile() ? { path: real, info } : null;
}

/** Single byte range per RFC 9110; null means "serve the whole file", false means unsatisfiable. */
export function parseRange(header, size) {
  if (!header) return null;
  const match = /^bytes=(\d*)-(\d*)$/.exec(header.trim());
  if (!match || (match[1] === '' && match[2] === '')) return null;
  let start, end;
  if (match[1] === '') { const suffix = Number(match[2]); if (suffix === 0) return false; start = Math.max(0, size - suffix); end = size - 1; }
  else { start = Number(match[1]); end = match[2] === '' ? size - 1 : Math.min(Number(match[2]), size - 1); }
  if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start >= size || start > end) return false;
  return { start, end };
}

export function kandevWorkspaceLookup(dbFile) {
  let statement = null;
  return async sessionId => {
    if (!statement) {
      const { DatabaseSync } = await import('node:sqlite');
      const db = new DatabaseSync(dbFile, { readOnly: true });
      db.exec('PRAGMA query_only = 1; PRAGMA busy_timeout = 2000;');
      statement = db.prepare(`SELECT coalesce(nullif(s.workspace_path, ''), e.workspace_path) AS workspace
        FROM task_sessions s LEFT JOIN task_environments e
          ON e.id = coalesce(nullif(s.task_environment_id, ''), nullif(s.environment_id, ''))
        WHERE s.id = ?`);
    }
    return statement.get(sessionId)?.workspace || null;
  };
}

/** Admit exactly what Kandev admits: replay the caller's credentials against a cheap authenticated read. */
export function kandevAuthorizer(originUrl, ttlMs = 60_000, clock = Date.now) {
  const origin = new URL(originUrl);
  const cache = new Map();
  return req => {
    const credentials = { authorization: req.headers.authorization ?? '', cookie: req.headers.cookie ?? '' };
    const key = createHash('sha256').update(JSON.stringify(credentials)).digest('hex');
    const hit = cache.get(key);
    if (hit && hit > clock()) return Promise.resolve(true);
    return new Promise(resolve => {
      const headers = { host: origin.host, accept: 'application/json' };
      if (credentials.authorization) headers.authorization = credentials.authorization;
      if (credentials.cookie) headers.cookie = credentials.cookie;
      const probe = http.request({ hostname: origin.hostname, port: Number(origin.port || 80), method: 'GET', path: '/api/v1/workspaces', headers, timeout: 5000 }, res => {
        res.resume();
        const ok = res.statusCode >= 200 && res.statusCode < 300;
        if (ok) { if (cache.size > 256) cache.clear(); cache.set(key, clock() + ttlMs); }
        resolve(ok);
      });
      probe.on('timeout', () => probe.destroy());
      probe.on('error', () => resolve(false));
      probe.end();
    });
  };
}

function safeFilename(name) {
  const ascii = name.replace(/[^\x20-\x7e]/g, '_').replace(/["\\]/g, '_');
  return `attachment; filename="${ascii}"; filename*=UTF-8''${encodeURIComponent(name)}`;
}

export function fileServer(options) { return http.createServer(fileHandler(options)); }

export function fileHandler({ roots, authorize, workspaceOf }) {
  return async (req, res) => {
    const reply = (status, text = '', extra = {}) => {
      if (res.headersSent) { res.destroy(); return; }
      res.writeHead(status, { 'Cache-Control': 'no-store', 'Content-Type': 'text/plain; charset=utf-8', ...MARKER, ...extra });
      res.end(req.method === 'HEAD' ? '' : text);
    };
    try {
      if (req.method !== 'GET' && req.method !== 'HEAD') return reply(405, 'Read only.', { Allow: 'GET, HEAD' });
      const url = new URL(req.url ?? '/', 'http://files.invalid');
      if (!url.pathname.startsWith(PREFIX)) return reply(404, 'Not found.');
      if (!(await authorize(req))) return reply(401, 'Authentication required.');
      const route = url.pathname.slice(PREFIX.length).split('/');
      if (route.length === 1 && route[0] === 'ping') return reply(204);
      if (route.length !== 2 || route[0] !== 'session' || !/^[A-Za-z0-9_-]{1,128}$/.test(route[1])) return reply(404, 'Not found.');
      const requested = url.searchParams.get('path') ?? '';
      let workspace = null;
      if (!path.isAbsolute(expandHome(requested))) {
        try { workspace = await workspaceOf(route[1]); }
        catch { return reply(503, 'Workspace lookup is unavailable.'); }
        if (!workspace) return reply(404, 'Session not found.');
      }
      const file = await resolveFile(requested, workspace, roots);
      if (!file) return reply(404, 'File not found.');
      const size = file.info.size;
      const etag = `"${size.toString(36)}-${Math.trunc(file.info.mtimeMs).toString(36)}"`;
      let range = parseRange(req.headers.range, size);
      // A changed file must never be stitched onto an earlier partial download.
      if (range && req.headers['if-range'] && req.headers['if-range'] !== etag) range = null;
      if (range === false) return reply(416, 'Range not satisfiable.', { 'Content-Range': `bytes */${size}` });
      const headers = {
        'Cache-Control': 'no-store', 'Content-Type': 'application/octet-stream', 'X-Content-Type-Options': 'nosniff',
        'Content-Disposition': safeFilename(path.basename(file.path)), 'Accept-Ranges': 'bytes', ETag: etag,
        'Last-Modified': new Date(file.info.mtimeMs).toUTCString(), ...MARKER,
      };
      const { start, end } = range ?? { start: 0, end: size - 1 };
      headers['Content-Length'] = String(size === 0 ? 0 : end - start + 1);
      if (range) headers['Content-Range'] = `bytes ${start}-${end}/${size}`;
      res.writeHead(range ? 206 : 200, headers);
      if (req.method === 'HEAD' || size === 0) { res.end(); return; }
      const stream = createReadStream(file.path, { start, end, highWaterMark: 1 << 20 });
      stream.on('error', () => res.destroy());
      res.on('close', () => stream.destroy());
      stream.pipe(res);
    } catch {
      reply(500, 'Download failed.');
    }
  };
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  const home = homedir();
  const configured = (process.env.FORGE_FILES_ROOTS || `${home}/projects:${home}/.kandev/tasks`).split(':').filter(Boolean);
  const roots = [];
  for (const root of configured) { try { roots.push(await realpath(expandHome(root))); } catch { console.warn(`Skipping missing root ${root}`); } }
  if (!roots.length) throw new Error('No readable FORGE_FILES_ROOTS.');
  const handler = fileHandler({
    roots,
    authorize: kandevAuthorizer(process.env.FORGE_ORIGIN_URL || 'http://127.0.0.1:38429'),
    workspaceOf: kandevWorkspaceLookup(process.env.FORGE_KANDEV_DB || `${home}/.kandev/data/kandev.db`),
  });
  const port = Number(process.env.FORGE_FILES_PORT || 38433);
  // Loopback serves the remote gateway; add a LAN address in the private env file for direct LAN use.
  for (const host of (process.env.FORGE_FILES_LISTEN || '127.0.0.1').split(',').map(s => s.trim()).filter(Boolean)) {
    http.createServer(handler).listen(port, host, () => console.log(`Forge files listening on ${host}:${port}`));
  }
}
