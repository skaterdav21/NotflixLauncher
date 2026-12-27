# Connecting the sync server (for Brock's Claude)

Goal: the **test** sync server runs on Brock's Cloudflare account, and the next test build of the app uses it. Do these in order. Work on `1.3.0-brock` with the latest `1.3.0` merged in. Commands run in `backend/sync` and need Node 22.13 or newer. How the server works is in `README.md`.

**Rules**
- Only the test server. The live one waits until John says go.
- `OWNER_SECRET` and `APP_KEYS` never go in a file in this repository (it is public), a commit, or the chat. Brock makes them and types them in himself, in his own terminal.
- Never replace an `OWNER_SECRET` that is already set: nobody would find their saved setup again.
- Leave request logs off (`observability` in `wrangler.jsonc`).

## 1. See what is already there

Brock may have done some of this by hand. Skip what is done.

```
npx wrangler@4 login
npx wrangler@4 whoami
npx wrangler@4 d1 list
npx wrangler@4 secret list --env test
```

The last one fails when the server doesn't exist yet. That is fine.

## 2. Database

If `nuvio-launcher-sync-test` isn't in the list:

```
npx wrangler@4 d1 create nuvio-launcher-sync-test
```

Put its ID in `wrangler.jsonc`, in the `database_id` under `env` → `test`. The ID isn't secret. Don't let Wrangler edit the file itself.

## 3. Secrets (Brock, in his own terminal)

Run this twice, for two different values, and save both in a password manager:

```
node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"
```

Then paste each one when asked:

```
npx wrangler@4 secret put OWNER_SECRET --env test
npx wrangler@4 secret put APP_KEYS --env test
```

If it asks whether to create the Worker, say yes.

## 4. Put it online

```
npm test
npm run deploy:test
```

It prints the address, ending in `.workers.dev`. Check it:

```
curl -i https://<address>/v1/state
npx wrangler@4 d1 migrations list DB --remote --env test
```

- The first must answer `403` with `{"error":"app"}`: it runs and only lets our app in. `unknown-device` instead means `APP_KEYS` isn't set.
- The second must say there is nothing left to apply.

## 5. Tell the app's builds

From the repository's folder. The address starts with `https://` and has no `/` at the end. The second command asks for the value: Brock pastes the same one as `APP_KEYS`.

```
gh variable set SETUP_SYNC_TEST_URL --repo Br0ck25/NuvioTVLauncher --body "https://<address>"
gh secret set SETUP_SYNC_TEST_APP_KEY --repo Br0ck25/NuvioTVLauncher
```

Without `gh`: the repository's Settings → Secrets and variables → Actions. Don't add `SETUP_SYNC_URL` or `SETUP_SYNC_APP_KEY`: those switch real releases from Google Drive to the live server.

## 6. Save the ID and build

1. Commit `wrangler.jsonc` with the ID, and merge it into `1.3.0`.
2. Start one test build from `1.3.0`:

```
gh workflow run livetv-build.yml --repo Br0ck25/NuvioTVLauncher --ref 1.3.0 -f test_build=true
```

3. Tell John the server's address and that the build has started.

## 7. Check it in the test build

Needs two devices signed in to the same Nuvio account.

1. First device: Settings → Account & Profiles → Sync to your other devices → Turn On. If this asks for Google Drive, the build didn't get the address (step 5).
2. Same place: Recovery Code. Write it down.
3. Second device: turn it on there too, then choose Add a Device on the first. Both show the same six digits. Confirm on both.
4. Change a setting on one. It should reach the other when that one is opened again.

If something fails, tell John which step and what the screen said.
