import assert from "node:assert/strict";
import { test } from "node:test";
import { execFile, spawn } from "node:child_process";
import { promisify } from "node:util";
import { once } from "node:events";
import { mkdtempSync, readFileSync, writeFileSync, rmSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createServer } from "node:net";
import { createDecipheriv } from "node:crypto";
import { digest, invitations, localRelayHost } from "./invitations.mjs";

test("the recovery helper accepts a private interface binding only on this host", () => {
  const interfaces = { lan: [{ family: "IPv4", address: "192.168.1.10" }] };
  assert.equal(localRelayHost(undefined, interfaces), "127.0.0.1");
  assert.equal(localRelayHost("192.168.1.10", interfaces), "192.168.1.10");
  assert.throws(() => localRelayHost("192.168.1.99", interfaces));
});

test("invites expire, can only be claimed once, and grant only the intended device", () => {
  let now = 0;
  const store = invitations(() => now);
  const credentialHash = digest("synthetic"), id = credentialHash.slice(0, 32);
  const request = { credentialHash, envelope: "x".repeat(100) };
  const ticket = store.issue(request);
  assert.ok(ticket);
  assert.equal(store.permits(id, credentialHash), false);
  assert.equal(store.claim(ticket), request.envelope);
  assert.equal(store.claim(ticket), undefined);
  assert.equal(store.permits(id, credentialHash), true);
  assert.equal(store.permits(id, digest("wrong")), false);
  now += 300000;
  assert.equal(store.permits(id, credentialHash), false);
  const next = store.issue(request);
  now += 300000;
  assert.equal(store.claim(next), undefined);
});

test("operator file, single claim, scoped registration, token refresh and revocation", async () => {
  const dir = mkdtempSync(join(tmpdir(), "forge-invite-"));
  const config = join(dir, "synthetic.json");
  writeFileSync(config, "{}");
  const reservation = createServer().listen(0, "127.0.0.1");
  await once(reservation, "listening");
  const port = reservation.address().port;
  await new Promise(resolve => reservation.close(resolve));
  const relay = "http://127.0.0.1:" + port;
  const env = { ...process.env, RELAY_PORT: String(port), RELAY_HOST: "127.0.0.1",
    KANDEV_URL: "http://127.0.0.1:1", KANDEV_TOKEN: "", RELAY_STATE: dir, GOOGLE_APPLICATION_CREDENTIALS: config };
  const child = spawn(process.execPath, ["relay/forge-relay.mjs"], { env, stdio: ["ignore", "pipe", "pipe"] });
  try {
    await once(child.stdout, "data", { signal: AbortSignal.timeout(5000) });
    const load = file => JSON.parse(readFileSync(file, "utf8"));
    const state = join(dir, "state.json");
    const admin = load(state).pairingKey;
    const call = (path, key, body, method = "POST") => fetch(relay + "/v1/" + path, {
      method, headers: key ? { Authorization: "Bearer " + key } : {}, body: body && JSON.stringify(body),
    });
    const profile = join(dir, "profile.json"), output = join(dir, "invite.json");
    writeFileSync(profile, JSON.stringify({ url: "http://192.168.1.10", token: "synthetic-profile" }));
    await promisify(execFile)(process.execPath, ["relay/invite.mjs", relay, profile, output], { env });
    const code = load(output);
    assert.equal(statSync(output).mode & 0o777, 0o600);
    assert.ok(!JSON.stringify(code).includes(admin));
    assert.ok(!JSON.stringify(code).includes("synthetic-profile"));
    const results = await Promise.all([1, 2].map(() => call("invitations/claim", null, { ticket: code.ticket })));
    assert.deepEqual(results.map(r => r.status).sort(), [200, 410]);
    const data = Buffer.from((await results.find(r => r.ok).json()).envelope, "base64url");
    const cipher = createDecipheriv("aes-256-gcm", Buffer.from(code.key, "base64url"), data.subarray(0, 12));
    cipher.setAuthTag(data.subarray(-16));
    const setup = JSON.parse(Buffer.concat([cipher.update(data.subarray(12, -16)), cipher.final()]));
    assert.equal(setup.profile.token, "synthetic-profile");
    const credential = setup.credential, id = digest(credential).slice(0, 32);
    const device = { id, transport: "fcm", token: "synthetic-token-for-testing", encryption_key: Buffer.alloc(32).toString("base64") };
    assert.equal((await call("devices", credential, { ...device, id: "another-device" })).status, 401);
    assert.equal((await call("devices", credential, device)).status, 200);
    assert.equal((await call("devices", credential, { ...device, token: device.token + "2" })).status, 200);
    assert.equal((await call("devices/" + id, credential, null, "GET")).status, 200);
    assert.equal((await call("devices/" + id + "/presence", credential, { task_id: "task" })).status, 200);
    assert.equal((await call("devices/another-device", credential, null, "DELETE")).status, 401);
    assert.equal((await call("devices", credential, null, "GET")).status, 401);
    assert.equal((await call("invitations", credential, {})).status, 401);
    const list = await (await call("devices", admin, null, "GET")).json();
    assert.deepEqual(Object.keys(list.devices[0]).sort(), ["added", "id", "name"]);
    assert.ok(!readFileSync(state, "utf8").includes(credential));
    assert.equal((await call("devices/" + id, admin, null, "DELETE")).status, 200);
    assert.equal((await call("devices", credential, device)).status, 401);
    assert.equal((await call("devices/" + id, credential, null, "GET")).status, 401);
  } finally {
    if (child.exitCode === null) {
      const exited = once(child, "exit");
      child.kill();
      await exited;
    }
    rmSync(dir, { recursive: true, force: true });
  }
});
