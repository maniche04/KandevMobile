import { test } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { mkdtempSync, mkdirSync, writeFileSync, symlinkSync, rmSync, realpathSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileServer, parseRange, kandevAuthorizer, kandevWorkspaceLookup } from './files.mjs';

function fixture() {
  const base = realpathSync(mkdtempSync(join(tmpdir(), 'forge-files-')));
  const root = join(base, 'projects'); const outside = join(base, 'secret');
  mkdirSync(join(root, 'app', 'build'), { recursive: true }); mkdirSync(outside);
  const big = Buffer.alloc(3 * 1024 * 1024 + 7); for (let i = 0; i < big.length; i++) big[i] = i % 251;
  writeFileSync(join(root, 'app', 'build', 'app.apk'), big);
  writeFileSync(join(outside, 'key'), 'private');
  symlinkSync(join(outside, 'key'), join(root, 'app', 'leak'));
  symlinkSync(outside, join(root, 'app', 'leakdir'));
  return { base, root, outside, big };
}

async function serve(options, callback) {
  const server = fileServer(options).listen(0, '127.0.0.1');
  await new Promise(resolve => server.on('listening', resolve));
  try { await callback(`http://127.0.0.1:${server.address().port}`); }
  finally { await new Promise(resolve => server.close(resolve)); }
}

test('ranges follow RFC 9110 single-range semantics', () => {
  assert.equal(parseRange(undefined, 10), null);
  assert.deepEqual(parseRange('bytes=0-3', 10), { start: 0, end: 3 });
  assert.deepEqual(parseRange('bytes=4-', 10), { start: 4, end: 9 });
  assert.deepEqual(parseRange('bytes=-3', 10), { start: 7, end: 9 });
  assert.deepEqual(parseRange('bytes=5-99', 10), { start: 5, end: 9 });
  assert.equal(parseRange('bytes=10-', 10), false);
  assert.equal(parseRange('bytes=-0', 10), false);
  assert.equal(parseRange('bytes=0-1,4-5', 10), null); // multi-range: serve whole file
});

test('streams session files of any size with resumable ranges', async () => {
  const { base, root, big } = fixture();
  const workspaces = { s1: join(root, 'app') };
  try {
    await serve({ roots: [root], authorize: async () => true, workspaceOf: async id => workspaces[id] ?? null }, async url => {
      const whole = await fetch(`${url}/forge-files/v1/session/s1?path=build/app.apk`);
      assert.equal(whole.status, 200);
      assert.equal(whole.headers.get('x-forge-files'), '1');
      assert.equal(whole.headers.get('accept-ranges'), 'bytes');
      assert.match(whole.headers.get('content-disposition'), /filename="app.apk"/);
      assert(Buffer.from(await whole.arrayBuffer()).equals(big));
      const etag = whole.headers.get('etag');
      const part = await fetch(`${url}/forge-files/v1/session/s1?path=build/app.apk`, { headers: { Range: 'bytes=1000-', 'If-Range': etag } });
      assert.equal(part.status, 206);
      assert.equal(part.headers.get('content-range'), `bytes 1000-${big.length - 1}/${big.length}`);
      assert(Buffer.from(await part.arrayBuffer()).equals(big.subarray(1000)));
      const stale = await fetch(`${url}/forge-files/v1/session/s1?path=build/app.apk`, { headers: { Range: 'bytes=1000-', 'If-Range': '"old"' } });
      assert.equal(stale.status, 200); await stale.arrayBuffer();
      const absolute = await fetch(`${url}/forge-files/v1/session/unknown?path=${encodeURIComponent(join(root, 'app', 'build', 'app.apk'))}`, { method: 'HEAD' });
      assert.equal(absolute.status, 200);
      assert.equal(absolute.headers.get('content-length'), String(big.length));
    });
  } finally { rmSync(base, { recursive: true, force: true }); }
});

test('paths cannot leave the roots, including through symlinks', async () => {
  const { base, root, outside } = fixture();
  try {
    await serve({ roots: [root], authorize: async () => true, workspaceOf: async () => join(root, 'app') }, async url => {
      for (const p of ['../../secret/key', 'leak', 'leakdir/key', join(outside, 'key'), '/etc/passwd', 'build', '', 'build/missing']) {
        const response = await fetch(`${url}/forge-files/v1/session/s1?path=${encodeURIComponent(p)}`);
        assert.equal(response.status, 404, p);
        assert(!(await response.text()).includes('private'));
      }
    });
  } finally { rmSync(base, { recursive: true, force: true }); }
});

test('read only, authenticated, and fails closed when the workspace lookup breaks', async () => {
  const { base, root } = fixture();
  try {
    await serve({ roots: [root], authorize: async req => req.headers.authorization === 'Bearer ok', workspaceOf: async () => { throw new Error('schema changed'); } }, async url => {
      const target = `${url}/forge-files/v1/session/s1?path=build/app.apk`;
      assert.equal((await fetch(target)).status, 401);
      assert.equal((await fetch(target, { method: 'POST', headers: { Authorization: 'Bearer ok' } })).status, 405);
      assert.equal((await fetch(target, { headers: { Authorization: 'Bearer ok' } })).status, 503);
      assert.equal((await fetch(`${url}/forge-files/v1/ping`, { headers: { Authorization: 'Bearer ok' } })).status, 204);
      assert.equal((await fetch(`${url}/forge-files/v1/session/bad%2Fid?path=x`, { headers: { Authorization: 'Bearer ok' } })).status, 404);
    });
  } finally { rmSync(base, { recursive: true, force: true }); }
});

test('authorization replays credentials against Kandev and caches only success', async () => {
  let probes = 0;
  const origin = http.createServer((req, res) => {
    probes++;
    res.writeHead(req.url === '/api/v1/workspaces' && req.headers.authorization === 'Bearer good' ? 200 : 401); res.end();
  }).listen(0, '127.0.0.1');
  await new Promise(resolve => origin.on('listening', resolve));
  try {
    const authorize = kandevAuthorizer(`http://127.0.0.1:${origin.address().port}`);
    assert.equal(await authorize({ headers: { authorization: 'Bearer good' } }), true);
    assert.equal(await authorize({ headers: { authorization: 'Bearer good' } }), true);
    assert.equal(probes, 1);
    assert.equal(await authorize({ headers: { authorization: 'Bearer bad' } }), false);
    assert.equal(await authorize({ headers: { authorization: 'Bearer bad' } }), false);
    assert.equal(probes, 3);
  } finally { await new Promise(resolve => origin.close(resolve)); }
  assert.equal(await kandevAuthorizer('http://127.0.0.1:9')({ headers: {} }), false); // Kandev down: deny
});

test('workspace lookup reads the session folder from a read-only database', async () => {
  const { DatabaseSync } = await import('node:sqlite');
  const base = mkdtempSync(join(tmpdir(), 'forge-files-db-'));
  const file = join(base, 'kandev.db');
  const db = new DatabaseSync(file);
  db.exec(`CREATE TABLE task_sessions (id TEXT, workspace_path TEXT, task_environment_id TEXT, environment_id TEXT);
    CREATE TABLE task_environments (id TEXT, workspace_path TEXT);
    INSERT INTO task_sessions VALUES ('direct', '/w/direct', 'e1', ''), ('viaenv', '', 'e1', '');
    INSERT INTO task_environments VALUES ('e1', '/w/env');`);
  db.close();
  try {
    const lookup = kandevWorkspaceLookup(file);
    assert.equal(await lookup('direct'), '/w/direct');
    assert.equal(await lookup('viaenv'), '/w/env');
    assert.equal(await lookup('missing'), null);
  } finally { rmSync(base, { recursive: true, force: true }); }
});
