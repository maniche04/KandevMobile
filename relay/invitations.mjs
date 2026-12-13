import { createHash, randomBytes, createCipheriv } from "node:crypto";

export const digest = value => createHash("sha256").update(value).digest("hex");
const lifetime = 5 * 60_000;

// The phone-facing URL must never determine where the helper sends the administrator key.
export function localRelayHost(host, interfaces) {
  if (!host || host === "0.0.0.0" || host === "localhost" || host === "127.0.0.1") return "127.0.0.1";
  if (host === "::" || host === "::1") return "[::1]";
  const local = Object.values(interfaces).flat().find(address => address?.address === host);
  if (!local) throw Error("RELAY_HOST must be a local interface address");
  return local.family === "IPv6" ? `[${host}]` : host;
}

// Only ciphertext and hashes live on the relay. Restarting invalidates outstanding invitations.
export function invitations(now = Date.now) {
  const pending = new Map();
  function prune() {
    for (const [id, entry] of pending) if (entry.until <= now()) pending.delete(id);
  }
  return {
    issue({ envelope, credentialHash }) {
      prune();
      if (pending.size >= 64 || typeof credentialHash !== "string" || !/^[0-9a-f]{64}$/.test(credentialHash) ||
          typeof envelope !== "string" || !/^[A-Za-z0-9_-]{40,12000}$/.test(envelope)) return;
      const id = credentialHash.slice(0, 32);
      if (pending.has(id)) return;
      const ticket = randomBytes(32).toString("base64url");
      pending.set(id, { hash: digest(ticket), envelope, credentialHash, until: now() + lifetime });
      return ticket;
    },
    claim(ticket) {
      prune();
      if (typeof ticket !== "string" || ticket.length !== 43) return;
      const hash = digest(ticket);
      for (const item of pending.values()) if (item.hash === hash) {
        const envelope = item.envelope;
        delete item.envelope;
        delete item.hash;
        return envelope;
      }
    },
    permits(id, hash) {
      prune();
      const item = pending.get(id);
      return Boolean(item && !item.hash && item.credentialHash === hash);
    },
    remove(id) { pending.delete(id); },
  };
}

// Recovery for operators without the old phone. Supply the approved routes privately.
export function seal(profile, relay) {
  const key = randomBytes(32), iv = randomBytes(12);
  const credential = randomBytes(32).toString("base64url");
  const cipher = createCipheriv("aes-256-gcm", key, iv);
  const envelope = Buffer.concat([iv, cipher.update(JSON.stringify({ profile, relay, credential })),
    cipher.final(), cipher.getAuthTag()]).toString("base64url");
  return { key: key.toString("base64url"), request: { envelope, credentialHash: digest(credential) } };
}
