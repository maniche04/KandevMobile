# forge-relay

Agent alerts for Forge that reach your phone even when Kandev doesn't: Tailscale off, away from home, phone asleep.

```
Kandev → forge-relay → Firebase Cloud Messaging → Forge
                     (encrypted alert contents)
```

- Watches Kandev's workspace feed and alerts on transitions only:
  - **needs you**: an approval or question that is still open after a few seconds; auto-approved permissions don't alert.
  - **turn finished**: includes the agent's last message.
  - **failed**: includes the error preview.
- Direct FCM alerts are encrypted with a per-phone AES-256-GCM key. Firebase sees ciphertext, not task titles or messages. Existing UnifiedPush devices continue to receive Web Push.
- Legacy Web Push payloads are end-to-end encrypted ([RFC 8291](https://www.rfc-editor.org/rfc/rfc8291), checked against the RFC test vector in `webpush.test.mjs`) and signed with VAPID ([RFC 8292](https://www.rfc-editor.org/rfc/rfc8292)). The push service never sees task titles or messages.
- Offline alerts include the agent profile, model and runner identity, plus the approval command/path or question preview, for the same presentation as live alerts.
- Zero dependencies; Node 22+. State (VAPID keys, pairing key, device tokens and encryption keys) lives in `~/.forge-relay/state.json` with mode 0600.
- When the phone is connected to Kandev, Forge's own monitor shows alerts and drops duplicate pushes.

## Prerequisites

This is optional. Use your own Node.js 22+ host, Kandev v0.98.0+ address, Firebase project
and Firebase service account. Phones need Google Play services for direct FCM. LAN/Tailscale
access to the relay is needed for pairing, token refresh and unpairing; FCM delivery then works
without an inbound connection to the relay. Do not expose the relay to the public internet.

## Firebase and APK setup

1. In your Firebase project, register Android package `ca.mslab.forge` for release and/or
   `ca.mslab.forge.debug` for debug. Download the matching `google-services.json` to `app/`.
   Both packages may be configured in one project file. Package names must match exactly;
   see [Firebase Android setup](https://firebase.google.com/docs/android/setup).
2. Build and install that variant using the [source build instructions](../README.md#build-from-source).
   Without a matching Firebase configuration, the app still builds and works, but FCM is unavailable.
3. Enable the Firebase Cloud Messaging HTTP v1 API. Create a service account with FCM send
   permission (for example Firebase Cloud Messaging API Admin), following the official
   [FCM authorization guide](https://firebase.google.com/docs/cloud-messaging/auth-server).
4. Save its JSON outside the repository, for example `~/.forge/firebase-service-account.json`,
   with mode 0600. This server credential is never installed in the APK. The app configuration
   and service account must belong to the same Firebase project.

For a private Android release, pass `-PforgeFirebase=true` to require a matching release configuration.
On the maintainer's Android runner this flag also stages `~/.forge/google-services.json` after the
worktree sync and removes the temporary copy on exit. Other builders must supply their own configuration
in `app/`. Omit the flag and configuration file for the standard build without Firebase.

## Install the systemd user service

```sh
mkdir -p "$HOME/.config/systemd/user" "$HOME/.forge"
chmod 700 "$HOME/.forge"
cp relay/forge-relay.service "$HOME/.config/systemd/user/"
```

Edit the copied unit's `ExecStart` to match your checkout path and `command -v node`.
Create private `~/.forge/relay.env` (absolute paths, no shell `$HOME` expansion):

```ini
KANDEV_URL=http://127.0.0.1:38429
KANDEV_TOKEN=YOUR_KANDEV_PAT_IF_AUTHENTICATED
RELAY_HOST=192.168.1.10
RELAY_PORT=38430
GOOGLE_APPLICATION_CREDENTIALS=/absolute/path/to/.forge/firebase-service-account.json
```

Replace the bind address with this host's actual private LAN/Tailscale address; omit the
KANDEV_TOKEN line if authentication is disabled. Default bind without configuration is
`0.0.0.0`; restrict access with your host firewall. State defaults to `~/.forge-relay`;
`RELAY_STATE` overrides the directory. Protect its device tokens, encryption keys and pairing key.

```sh
chmod 600 "$HOME/.forge/relay.env" "$HOME/.forge/firebase-service-account.json"
systemctl --user daemon-reload
systemctl --user enable --now forge-relay
journalctl --user -u forge-relay -n 50
curl --fail http://192.168.1.10:38430/v1/info
curl --fail http://192.168.1.10:38430/v1/health
```

Info should show `fcm: true`; that means a credential file was loaded, not that delivery was
verified. Health shows `idle` until the first device registers, then `live` once Kandev acknowledges the subscription.
Read the pairing key from the private service log or state file; do not post it in an issue. Enable user lingering if this service must run
while logged out (see the [remote service guide](../remote/README.md#2-install-the-gateway-and-tunnel-services)).

## Pair a phone

1. Install the Firebase-configured Forge release APK on a phone with Google Play services and allow notifications.
2. In Forge, open **Settings → Alerts when away**, enter your relay’s reachable LAN/Tailscale address (port 38430), enter the pairing key, then tap **Pair this phone**. Pairing needs the home network or Tailscale once; after that, alerts arrive anywhere. No ntfy app is required.
3. Tap **Send test**. For an existing ntfy pairing, tap **Change**, then **Pair this phone**; leave the key blank to reuse the saved key. Successful pairing removes the old ntfy subscription.

FCM token changes are saved and registered immediately when the relay is reachable. A failed registration retries when Forge next enters the foreground. The phone must reach the relay to finish that update. Unpairing requires the relay to be reachable.

The relay removes a phone when FCM reports its token as unregistered (for example after a reinstall) and logs the
removal. Each time Forge comes to the foreground with the relay reachable, it checks that it is still registered and
pairs again if not; Settings shows when the relay last confirmed the phone.

## Add another phone

Update the whole relay directory and both apps before using invitations. Existing manual pairing is still
supported. LAN-only users can skip the relay entirely and enter the server address in Forge.

1. On a phone paired with the relay's administrator key, go to **Settings → Paired phones → Add another phone**.
   Check the listed direct routes. Their existing Kandev API tokens go to the recipient. For a separate
   Kandev identity use the operator file method below with a newly issued token.
2. Optional Cloudflare access requires a [fresh approval](../remote/README.md#3-publish-and-enroll) for the
   recipient. Select **Include new remote access** and pick that file on the issuing phone. Delete transfer
   copies afterward. The issuing phone's Cloudflare credentials stay on that phone.
3. Tap **Create code**. On the new installation, choose **Scan setup QR** and allow the camera when prompted.
   Check the relay address before tapping **Review**. This consumes the code once. Closing the QR display
   does not invalidate it. Finish pairing within five minutes of creation. A relay restart expires all unused codes.
4. Check the server addresses. For away alerts, use a build configured for this Firebase project and enable
   **Pair away alerts and send a test**. Tap **Connect** and allow notifications. Forge waits for the test
   to arrive. If delivery is unconfirmed, check **Delivery log** and **Send test** before retiring the old phone.
   Without Firebase, or with the checkbox cleared, Forge imports only the server routes.

Each invitation uses an AES-GCM encrypted profile. The QR or file holds the decryption key and a one-time ticket.
Treat it like a password. The relay keeps pending ciphertext and hashes in memory. The recipient receives
a credential for its own alert registration and generates a new alert encryption key locally. Use HTTPS or
Tailscale for pairing, especially on shared networks. Plain LAN HTTP exposes registration traffic.

**Settings → Paired phones → List phones** on an administrator phone shows registrations and the latest send
attempt since relay startup. **Revoke alerts** removes a registration. A manually paired phone holds the shared
administrator key. Rotate that key and re-pair affected phones if it was exposed. Revoke Cloudflare and Kandev
credentials separately. On a phone you still have, **Alerts when away → Unpair** removes its own registration.

### Recovery without the old phone

On the relay host, prepare a private JSON file outside the checkout. Use a fresh Cloudflare enrollment file
or a direct profile such as `{"url":"http://192.168.1.10:38429","token":""}`. Optional `local` and `tailscale`
objects have `url` and `token` fields and require a matching `workspaceAnchor`. Use your actual addresses.
Run the helper with the service's `RELAY_STATE`, `RELAY_PORT` and `RELAY_HOST` if customized. It contacts
the running relay on loopback or its configured local interface. The first argument is the address reachable from the phone.

```sh
node relay/invite.mjs http://192.168.1.10:38430 "$HOME/.forge/new-profile.json" "$HOME/.forge/phone-invite.json"
```

Transfer only the private invitation file to the phone. Choose **Open invite** on the Connect screen,
review the addresses and connect. Delete the transfer copies. Use a fresh invitation if interrupted.

## How alerts are delivered

The relay requests high priority for approvals, questions, failures and explicit test alerts. Routine turn
completions use normal FCM priority by default and may arrive later while the phone sleeps. To opt in to high
priority for completions on one phone, use **Settings → Alerts when away → Change**, check **Request immediate
turn completion alerts**, then pair again. Update the relay together with the app to use this setting.
Forge reports the visible task to the relay, which skips it (`skip … (on screen)` in the log).
Forge's own live connection only posts an alert when no push arrived within 15 seconds, or at once on a
phone that isn't paired; a push that arrives after such a fallback updates it without a second sound. After a Kandev
outage the relay compares the reloaded tasks with their last known state and alerts on turns that ended meanwhile.

**Settings → Delivery log** on the phone lists each alert with its arrival time, delay, transport, priority (`high→normal`
means FCM lowered it) and what Forge did with it. The relay logs one `push <kind> <device> <status> <ms>` line per send.

## Resource limits

With no devices enrolled, the relay closes its watcher and stops health checks. With devices enrolled it keeps
one workspace subscription and checks server health once a minute. Repeated disconnects use randomized
exponential backoff until the connection has been stable for a minute. Full catch-up scans run on connection or
recovery, at most once per minute. A brief reconnect also checks known active jobs first.

The relay limits simultaneous Kandev reads to six and push deliveries to four. It coalesces updates per task
and holds up to 1,024 distinct task checks. Overflow requests a catch-up scan. Transient activity that starts
and finishes between scans may be missed during extreme load or outages.

## API

Pairing-key routes also accept an invited phone’s credential for its own FCM registration only.

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/v1/invitations` | Admin | Store an encrypted profile and credential hash for five minutes |
| POST | `/v1/invitations/claim` | Single-use ticket | Retrieve the encrypted profile |
| GET | `/v1/devices` | Admin | List device IDs, names, registration dates and last attempt times |
| GET | `/v1/health` | — | Kandev link state, device and task counts |
| GET | `/v1/info` | — | VAPID public key and FCM availability |
| POST | `/v1/devices` | pairing key | Register `{id, transport:"fcm", token, encryption_key, name, immediate_completions?}` or legacy `{id, endpoint, p256dh, auth, name}` |
| GET | `/v1/devices/:id` | pairing key | Registration check: `{ok, transport, name, added, last}`, or 404 `unknown device` |
| DELETE | `/v1/devices/:id` | pairing key | Unpair |
| POST | `/v1/devices/:id/presence` | pairing key | `{task_id, ttl}`: the task on screen (alerts for it are skipped); `task_id: null` clears it |
| POST | `/v1/devices/:id/test` | pairing key | Send a test alert |

Run `node --test relay/*.test.mjs` for FCM authentication, payload encryption, UTF-8 limits and relay registration checks. Android unit tests also decrypt a shared Node-generated fixture and reject tampering.

Run `node relay/webpush.test.mjs` to re-check the encryption.

## Troubleshooting and maintenance

- FCM unavailable in the app: rebuild the installed variant with a matching Firebase package.
- Info reports `fcm: false`: check the service-account path in the unit environment and restart.
- Pairing fails: check the private route, port/firewall and pairing key.
- Pairing works but test delivery fails: check Google Play services, notification permission,
  API enablement, service-account permission and matching Firebase projects. Inspect private relay logs.
- Back up relay state privately to retain paired devices. Unpair a retired phone before discarding it;
  disable the service and revoke the service account when removing the deployment.
