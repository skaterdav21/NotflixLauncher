# Setup Sync's server

A small Cloudflare Worker with one D1 database. It keeps each person's setup **locked on their own device before it is sent**, and passes the key between their devices without being able to open it. A copy of the whole database shows no playlist, login, setting, profile name or device name.

The app uses it when it is built with `SETUP_SYNC_URL` (in `local.properties`); without it, Setup Sync stays on Google Drive. The app's side is `livetv/sync/SetupVault.kt` and `SetupLock.kt`.

- **Test:** `npm test` (needs Node 22.13 or newer, nothing to install)
- **Test the app against it:** `node tools/serve.js`, then `SETUP_SYNC_TEST_URL=http://127.0.0.1:8799 ./gradlew :app:testFullDebugUnitTest --tests '*SetupVaultServerTest'` (skipped without that address)
- **Deploy:** `npm run deploy`; for test builds of the app, `npm run deploy:test`

## First time

The test server comes first, step by step in [CONNECT.md](CONNECT.md). For the live one, the same without `test`:

1. `npx wrangler@4 login`
2. `npx wrangler@4 d1 create nuvio-launcher-sync`, and put the ID it prints in the first `database_id` in `wrangler.jsonc`.
3. `npx wrangler@4 secret put OWNER_SECRET`: a new one, 40 or more random characters. **Keep a copy in a password manager.** Without the same secret no account finds its saved setup again when it adds a device.
4. `npx wrangler@4 secret put APP_KEYS`: a long random key our builds send, so other apps can't use this server. The same key goes in the repository's secret `SETUP_SYNC_APP_KEY`, never in the code. Without `APP_KEYS` every app is let in.
5. `npm run deploy`, then put the address it prints in the repository's variable `SETUP_SYNC_URL`.

**Changing the app key:** put both in `APP_KEYS`, separated by a comma, ship an update with the new one, and take the old one out once few people still have the old version. The key is inside every APK, so it only keeps honest apps away. What keeps the load down are the limits below, and what keeps setups private is their own lock: neither depends on this key.

Test builds use the test server only, as their signing key is public in this repository: its address and key go in the variable `SETUP_SYNC_TEST_URL` and the secret `SETUP_SYNC_TEST_APP_KEY` (used by `livetv-build.yml` with "Test build" on). Every other build uses the two without `TEST`.

## What it knows

| It keeps | It doesn't keep |
|---|---|
| The Nuvio account's ID, scrambled with `OWNER_SECRET` | The ID itself, the email address, the login |
| Each device's public key, and the last day it synced | Names of devices or profiles |
| Locked records, their size and version | The key, the recovery code, or anything that opens them |
| Hashes of proofs made from the key and the code | The proofs |

Addresses are counted by Cloudflare to stop floods, not stored. Request logs are off (`observability`); leave them off. Cloudflare can rewind the database for up to 30 days, so something deleted is really gone after that.

## Asking

Every request is JSON and carries `x-time` (milliseconds) and `x-signature`: the device's P-256 key (ECDSA, SHA-256, 64 bytes `r` then `s`, base64url) over these lines, joined with `\n`:

```
host
METHOD
/path
x-time
base64url(SHA-256(body))
```

Every request has our app's key in `x-app`. Devices the server knows also send `x-device`. The two rows marked *login* send `Authorization: Bearer <Nuvio access token>` instead. Everything binary is base64url without `=`. A refusal is `{"error": "..."}`; `clock` also has `now`, for a TV whose clock is wrong.

| Request | Who | Sends | Gets |
|---|---|---|---|
| `POST /v1/devices` | *login* | `signKey`, `hello`? | `device`, `expiresAt`; 404 `nothing-saved` |
| `POST /v1/vaults` | *login* | `signKey`, `keyProof`, `codeProof`?, `wrappedKey`?, `startOver`? | `device`, `epoch`, `change` |
| `GET /v1/join` | waiting | | `reply`, `key`, `expiresAt` |
| `PUT /v1/join/reveal` | waiting | `reveal` | |
| `POST /v1/join/code` | waiting | `codeProof` | `wrappedKey`, `epoch` |
| `POST /v1/join/finish` | waiting | `keyProof` | |
| `GET /v1/state` | in | | `epoch`, `change`, `hasCode`, `eraseAt`, `records`, `waiting`, `key` |
| `PUT /v1/devices/<id>/reply` | in | `reply` | |
| `PUT /v1/devices/<id>/key` | in | `key` | |
| `DELETE /v1/devices/<id>` | in | | refuses a waiting device |
| `GET /v1/records/<name>` | in | | `version`, `epoch`, `body` |
| `PUT /v1/records/<name>` | in | `from`, `version`, `epoch`, `body` | 409 `changed`: read, combine, try again |
| `PUT /v1/code` | in | `epoch`, `codeProof`, `wrappedKey` | |
| `POST /v1/key` | in | `epoch`, `change`, `keyProof`, `codeProof`?, `wrappedKey`?, `keys`, `records` | takes out every device not in `keys` |
| `POST /v1/keep` | in | | undoes someone's Start Over |
| `POST /v1/leave` | in | | this device stops syncing; the rest stays |
| `DELETE /v1/vault` | in | | erases everything now |

Records: `shared` (the setup, up to 1.9 million characters; the copy before the last save is `shared.previous`), `devices` (the list of devices), and `device.<id>` (one device's own choices, up to 200,000).

## What the app must do

The server can't check these, and the promise rests on them.

- **Key:** 32 random bytes made on the first device. From it, with HKDF-SHA-256 and a different label each: the record key and `keyProof` (32 bytes).
- **Recovery code:** 128 random bits. From it, the same way: the key that wraps the sync key, and `codeProof`. Never let someone pick their own code.
- **Records:** compress, pad to a fixed step, then AES-256-GCM with a new random nonce. Bind the record's name, version and epoch into it, and refuse a record whose version is lower than the last one seen.
- **Adding a device:** `hello` is a hash of the new device's public key and a random number. `reply` is the other TV's public key and its own random number. Only then `reveal` opens the hash. Both show six digits made from all four, and the person confirms on **both** that they match: the new device uses no key before that, since the server could have sent its own. The approving TV checks `reveal` against `hello` first.
- **The list of devices:** each device puts its ID, name and a public key of its own (`box`) in the locked `devices` record, and looks again whenever that record's version changes (`SetupDevices.kt`).
- **Changing the key** (removing a lost device): take the other devices' public keys from the locked `devices` record, **never from the server**, which could add one of its own. Lock the new key with the old one inside the seal, so the others know it came from a device of theirs. Seal it for the device that makes the change too: if the answer gets lost, it finds the new key like the others do. `shared.previous` stays locked under the name `shared`, as the server only moves it. A device that can't open the new key (not on the list, or away for two changes) has to be approved again. The recovery code ends with the old key, so the app offers a new one.
- **After a Nuvio password change or a new login:** nothing. Sync doesn't depend on either.

## Limits

120 requests a minute from one address and from one device, 10 with a Nuvio login. 20 devices, 3 waiting at a time for 10 minutes, and 3 Start Overs in seven days. A Nuvio login is checked against Nuvio's published key and must be unexpired. While it is valid, someone who had taken over this server could use a login sent at that moment, so the app sends it only for the two *login* requests.
