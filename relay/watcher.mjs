// One owner per socket, including subscription, health checks and reconnect timers.
export function watcher({ open, health, receive, reconcile, log, clock = globalThis, random = Math.random }) {
  let current, retry, stable, timeout, watchdog, backoff = 1000, state = "idle";
  function detach() {
    clock.clearTimeout(timeout);
    clock.clearTimeout(stable);
    clock.clearInterval(watchdog);
    const socket = current;
    current = null;
    socket?.close();
  }
  function failed(socket, reason) {
    if (current !== socket || state === "idle" || retry) return;
    state = "offline";
    detach();
    const wait = Math.round(backoff * (1 + random() / 4));
    backoff = Math.min(60_000, backoff * 2);
    log("Kandev link down", reason, "retrying in", wait, "ms");
    retry = clock.setTimeout(() => { retry = null; connect(); }, wait);
  }
  function connect() {
    state = "connecting";
    try { current = open(); }
    catch (error) { failed(current, error.message); return; }
    const socket = current;
    const id = crypto.randomUUID();
    timeout = clock.setTimeout(() => failed(socket, "subscription timeout"), 15_000);
    socket.onopen = () => {
      if (socket !== current) return;
      try { socket.send(JSON.stringify({ id, type: "request", action: "user.subscribe", payload: {} })); }
      catch (error) { failed(socket, error.message); }
    };
    socket.onmessage = ({ data }) => {
      if (current !== socket) return;
      let message;
      try { message = JSON.parse(data); } catch { return; }
      if (message?.id === id && state === "connecting") {
        if (message.type !== "response" || message.payload?.success === false) {
          failed(socket, "subscription rejected");
          return;
        }
        clock.clearTimeout(timeout);
        state = "live";
        stable = clock.setTimeout(() => { backoff = 1000; }, 60_000);
        watchdog = clock.setInterval(async () => {
          try { await health(); } catch { failed(socket, "health check failed"); }
        }, 60_000);
        reconcile();
        log("connected to Kandev");
      } else if (message?.type === "notification") receive(message);
    };
    socket.onerror = () => failed(socket, "socket error");
    socket.onclose = () => failed(socket, "closed");
  }
  return {
    get state() { return state; },
    start() { if (state === "idle") connect(); },
    stop() {
      state = "idle";
      clock.clearTimeout(retry);
      retry = null;
      detach();
      backoff = 1000;
    },
  };
}

// Bound both concurrent operations and retained work.
export function pool(limit, capacity) {
  let active = 0;
  const waiting = [];
  return async function run(operation) {
    if (active < limit) active++;
    else {
      if (waiting.length >= capacity) throw new Error("Relay queue full");
      await new Promise(resolve => waiting.push(resolve));
    }
    try { return await operation(); }
    finally {
      if (waiting.length) waiting.shift()();
      else active--;
    }
  };
}

export function signals(task) {
  const summary = task.status_summary;
  const sessionState = summary?.primary_session?.state || task.primary_session_state || "";
  return {
    running: Boolean(summary?.has_running_session) || ["RUNNING", "STARTING"].includes(sessionState),
    pending: summary ? summary.pending_action || null :
      task.primary_session_pending_action || task.task_pending_action || null,
    sessionState,
    state: task.state,
  };
}

export function needsRead(message, known) {
  const { action, payload } = message;
  const id = payload?.task_id || (typeof action === "string" && action.startsWith("task.") && payload?.id);
  if (!id || typeof id !== "string") return;
  const before = known.get(id);
  if (action === "session.state_changed" && (!payload.new_state || payload.new_state === before?.sessionState)) return;
  if (action === "session.pending_action_changed" && before && (payload.pending_action || null) === before.pending) return;
  if (action === "task.deleted") { known.delete(id); return; }
  if (!["task.status_summary.updated", "session.state_changed", "session.pending_action_changed",
    "task.state_changed", "task.updated", "task.created"].includes(action)) return;
  if (payload.status_summary && typeof payload.status_summary === "object") {
    const now = signals(payload);
    // Keep the old state until a potential alert has been confirmed authoritatively.
    if (!(before?.running && !now.running) && !(now.pending && !before?.pending)) {
      known.set(id, now);
      return;
    }
  }
  return id;
}
