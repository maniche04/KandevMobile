#!/usr/bin/env node
// Run locally alongside forge-relay. Only the public relay origin and private file paths are arguments.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { seal, localRelayHost } from "./invitations.mjs";

async function invite() {
  const [address, input, output] = process.argv.slice(2);
  if (!address || !input || !output) throw Error("Usage: node relay/invite.mjs RELAY_ORIGIN PROFILE_JSON OUTPUT_JSON");
  const url = new URL(address);
  if (!["http:", "https:"].includes(url.protocol) || url.username || url.password ||
      url.pathname !== "/" || url.search || url.hash) throw Error("Use a relay origin.");
  if (fs.existsSync(output)) throw Error("Choose a new output file.");
  const { pairingKey } = JSON.parse(fs.readFileSync(path.join(process.env.RELAY_STATE ||
    path.join(os.homedir(), ".forge-relay"), "state.json"), "utf8"));
  const { server, url: primary, token = "", access, local, tailscale, workspaceAnchor } =
    JSON.parse(fs.readFileSync(input, "utf8"));
  if (!(server || primary) || ((local || tailscale) && !workspaceAnchor))
    throw Error("Missing primary address or workspace anchor for alternate routes.");
  const { key, request } = seal({ url: server || primary, token, access, local, tailscale, workspaceAnchor }, url.origin);
  const port = Number(process.env.RELAY_PORT || 38430);
  const host = localRelayHost(process.env.RELAY_HOST, os.networkInterfaces());
  const response = await fetch(`http://${host}:${port}/v1/invitations`, {
    method: "POST", headers: { Authorization: `Bearer ${pairingKey}`, "Content-Type": "application/json" },
    body: JSON.stringify(request), redirect: "error", signal: AbortSignal.timeout(10000),
  });
  if (response.status !== 201) throw Error("Invitation rejected.");
  const { ticket } = await response.json();
  fs.writeFileSync(output, JSON.stringify({ forge: 1, relay: url.origin, key, ticket }), { flag: "wx", mode: 0o600 });
  console.log("Private invitation ready. Open it in Forge within five minutes and delete the transfer copy.");
}

invite().catch(() => {
  console.error("Could not create invitation. Check the relay, profile and private output path.");
  console.error("Usage: node relay/invite.mjs RELAY_ORIGIN PROFILE_JSON NEW_OUTPUT_JSON");
  process.exitCode = 1;
});
