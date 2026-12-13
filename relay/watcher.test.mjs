import assert from "node:assert/strict";
import { test } from "node:test";
import { watcher, needsRead, pool } from "./watcher.mjs";

function harness() {
  const timers = new Set(), sockets = [], messages = [];
  let scans = 0;
  const clock = {
    setTimeout(fn, ms) { const timer = { fn, ms }; timers.add(timer); return timer; },
    clearTimeout(timer) { timers.delete(timer); },
    setInterval(fn) { this.tick = fn; },
    clearInterval() { this.tick = null; },
  };
  const link = watcher({
    clock, random: () => 0, log() {},
    open() {
      const socket = {
        send(raw) { this.id = JSON.parse(raw).id; },
        close() { this.closed = true; },
        emit(message) { this.onmessage({ data: JSON.stringify(message) }); },
        ack(success = true) {
          this.onopen();
          this.emit({ type: "response", id: this.id, payload: { success } });
        },
      };
      sockets.push(socket);
      return socket;
    },
    async health() { throw Error("down"); },
    receive(message) { messages.push(message); },
    reconcile() { scans++; },
  });
  function fire(ms) {
    const timer = [...timers].find(t => t.ms === ms);
    assert.ok(timer, "expected timer " + ms);
    timers.delete(timer);
    timer.fn();
  }
  return { link, clock, timers, sockets, messages, fire, scans: () => scans };
}

test("late close, message and error from replaced watcher cannot restart or duplicate it", async () => {
  const { link, clock, sockets, timers, messages, fire, scans } = harness();
  link.start();
  link.start();
  assert.equal(sockets.length, 1);
  const old = sockets[0];
  old.ack();
  await clock.tick();
  assert.ok(old.closed);
  fire(1000);
  sockets[1].ack();
  old.onclose();
  old.onerror();
  old.emit({ type: "notification" });
  assert.equal(messages.length, 0);
  assert.equal(scans(), 2);
  assert.equal(link.state, "live");
  assert.equal(timers.size, 1);
  link.stop();
  sockets[1].onclose();
  assert.equal(timers.size, 0);
  assert.equal(link.state, "idle");
});

test("subscription timeout and rejection back off until stable acknowledgement", () => {
  const { link, sockets, fire, scans } = harness();
  link.start();
  sockets[0].onopen();
  sockets[0].emit({ type: "response", id: "other" });
  assert.equal(link.state, "connecting");
  fire(15000);
  fire(1000);
  sockets[1].ack(false);
  assert.equal(scans(), 0);
  fire(2000);
  sockets[2].ack();
  sockets[2].onclose();
  fire(4000);
  sockets[3].ack();
  fire(60000);
  sockets[3].onclose();
  fire(1000);
  assert.equal(sockets.length, 5);
  link.stop();
});

test("metadata and unchanged summaries require no task reads, transitions keep their baseline", () => {
  const known = new Map();
  const summary = status_summary => needsRead({ action: "task.status_summary.updated",
    payload: { task_id: "t", status_summary } }, known);
  assert.equal(needsRead({ action: "session.state_changed", payload: { task_id: "t", metadata: {} } }, known), undefined);
  for (let i = 0; i < 100; i++) assert.equal(summary({ has_running_session: true }), undefined);
  assert.equal(summary({ pending_action: "question" }), "t");
  assert.equal(summary({ has_running_session: false }), "t");
  assert.equal(known.get("t").running, true);
  needsRead({ action: "task.deleted", payload: { id: "t" } }, known);
  assert.equal(known.size, 0);
});

test("bounded pool handles a burst and returns permits on error", async () => {
  const run = pool(4, 96);
  let active = 0, maximum = 0;
  const batch = Array.from({ length: 100 }, () => run(async () => {
    maximum = Math.max(maximum, ++active);
    await new Promise(resolve => setImmediate(resolve));
    active--;
  }));
  await assert.rejects(run(() => {}), /queue full/);
  await Promise.all(batch);
  assert.equal(maximum, 4);
  await assert.rejects(run(() => { throw Error("failed"); }), /failed/);
  assert.equal(await run(() => 42), 42);
});
