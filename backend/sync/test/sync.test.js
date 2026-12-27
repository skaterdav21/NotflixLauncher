import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { beforeEach, test } from "node:test";
import { forgetNuvioKeys, sha256, signedText, toBase64 } from "../src/auth.js";
import worker from "../src/index.js";

const { subtle } = crypto;
const ES256 = { name: "ECDSA", namedCurve: "P-256" };
const SIGN = { name: "ECDSA", hash: "SHA-256" };
const DAY = 86_400_000;
const bytes = (text) => new TextEncoder().encode(text);

/** D1 over SQLite itself: a batch is one transaction, as on Cloudflare. */
function database() {
  const db = new DatabaseSync(":memory:");
  db.exec(readFileSync(new URL("../migrations/0001_start.sql", import.meta.url), "utf8"));
  const prepare = (sql, values = []) => {
    const named = /\?\d/.test(sql) ? [Object.fromEntries(values.map((v, i) => ["?" + (i + 1), v]).filter(([k]) => sql.includes(k)))] : values;
    const run = () => {
      const s = db.prepare(sql);
      if (/^\s*SELECT/.test(sql)) return { results: s.all(...named), meta: { changes: 0 } };
      return { results: [], meta: { changes: Number(s.run(...named).changes) } };
    };
    return { run: async () => run(), now: run, first: async () => run().results[0] ?? null, bind: (...v) => prepare(sql, v) };
  };
  return {
    raw: db, prepare,
    async batch(steps) {
      db.exec("BEGIN");
      try {
        const done = steps.map((s) => s.now());
        db.exec("COMMIT");
        return done;
      } catch (e) {
        db.exec("ROLLBACK");
        throw e;
      }
    },
  };
}

let env, now, nuvio;
beforeEach(async () => {
  forgetNuvioKeys();
  now = Date.UTC(2026, 11, 25);
  Date.now = () => now;
  nuvio = await subtle.generateKey(ES256, true, ["sign", "verify"]);
  const jwk = { ...(await subtle.exportKey("jwk", nuvio.publicKey)), kid: "k1", alg: "ES256" };
  globalThis.fetch = async (url) => {
    assert.equal(String(url), "https://nuvio.test/jwks");
    return Response.json({ keys: [jwk] });
  };
  env = { DB: database(), NUVIO_KEYS_URL: "https://nuvio.test/jwks", OWNER_SECRET: "s".repeat(40) };
});

async function login(person, change = {}, by = nuvio.privateKey, head = {}) {
  const part = (o) => toBase64(bytes(JSON.stringify(o)));
  const text = part({ alg: "ES256", kid: "k1", ...head }) + "." +
    part({ sub: person, email: person + "@mail.test", aud: "authenticated", exp: now / 1000 + 3600, ...change });
  return text + "." + toBase64(await subtle.sign(SIGN, by, bytes(text)));
}
async function device() {
  const keys = await subtle.generateKey(ES256, true, ["sign", "verify"]);
  return { keys, signKey: toBase64(await subtle.exportKey("raw", keys.publicKey)), id: null };
}
async function ask(who, method, path, body, { token, time = now, signed, host = "https://sync.test" } = {}) {
  const url = new URL(host + path);
  const text = body === undefined ? "" : JSON.stringify(body);
  const signature = await subtle.sign(SIGN, who.keys.privateKey, bytes(await signedText(method, signed ?? url, String(time), text)));
  const headers = { "x-time": String(time), "x-signature": toBase64(signature) };
  if (who.id) headers["x-device"] = who.id;
  if (token) headers.authorization = "Bearer " + token;
  const r = await worker.fetch(new Request(url, { method, headers, body: text || undefined }), env);
  return { status: r.status, ...(await r.json()) };
}
const proof = (name) => sha256("proof of " + name);
async function start(person = "ann", more = {}) {
  const tv = await device();
  const made = await ask(tv, "POST", "/v1/vaults", { signKey: tv.signKey, keyProof: await proof("key1"), codeProof: await proof("code1"), wrappedKey: "wrapped1", ...more }, { token: await login(person) });
  tv.id = made.device;
  return Object.assign(tv, { made });
}
async function join(person = "ann", hello) {
  const phone = await device();
  const asked = await ask(phone, "POST", "/v1/devices", { signKey: phone.signKey, hello }, { token: await login(person) });
  phone.id = asked.device;
  return Object.assign(phone, { asked });
}
const save = (who, name, from, version, body, epoch = 1) => ask(who, "PUT", "/v1/records/" + name, { from, version, epoch, body });
const rows = (table) => env.DB.raw.prepare("SELECT * FROM " + table).all();

test("nothing stored names the person, their login or a proof", async () => {
  const tv = await start("ann-account-id");
  await save(tv, "shared", 0, 1, "locked");
  const all = JSON.stringify(["vaults", "devices", "records"].map(rows));
  for (const secret of ["ann-account-id", "mail.test", await login("ann-account-id"), await proof("key1"), await proof("code1")]) assert.ok(!all.includes(secret));
});

test("a login that isn't Nuvio's, is old, or is for something else is refused", async () => {
  const other = await subtle.generateKey(ES256, true, ["sign", "verify"]);
  const good = await login("ann");
  const [h, , s] = good.split(".");
  const swapped = [h, toBase64(bytes(JSON.stringify({ sub: "bob", aud: "authenticated", exp: now / 1000 + 60 }))), s].join(".");
  for (const token of [
    undefined, "x.y.z", swapped, await login("ann", {}, other.privateKey), await login("ann", { exp: now / 1000 - 1 }), await login("ann", { exp: undefined }),
    await login("ann", { aud: "anon" }), await login("ann", { is_anonymous: true }), await login(undefined), await login("ann", {}, nuvio.privateKey, { alg: "none" }), await login("ann", {}, nuvio.privateKey, { alg: "HS256" }),
  ]) {
    const tv = await device();
    const r = await ask(tv, "POST", "/v1/devices", { signKey: tv.signKey }, { token });
    assert.deepEqual([r.status, r.error], [401, "nuvio-login"]);
  }
  const tv = await device();
  assert.equal((await ask(tv, "POST", "/v1/devices", { signKey: tv.signKey }, { token: good })).error, "nothing-saved");
});

test("Nuvio being down stops only new logins", async () => {
  const tv = await start();
  forgetNuvioKeys();
  globalThis.fetch = async () => { throw new Error("down"); };
  assert.equal((await join()).asked.status, 503);
  assert.equal((await ask(tv, "GET", "/v1/state")).status, 200);
});

test("only the device itself can ask: signature, time, address, body and place all count", async () => {
  const tv = await start(), stranger = await device();
  const state = (who, more) => ask(who, "GET", "/v1/state", undefined, more);
  assert.equal((await state(tv)).status, 200);
  assert.equal((await state({ ...stranger, id: tv.id })).error, "signature");
  assert.equal((await state({ ...tv, id: "nobody" })).error, "unknown-device");
  const late = await state(tv, { time: now - 6 * 60_000 });
  assert.deepEqual([late.error, late.now], ["clock", now]);
  assert.equal((await state(tv, { signed: new URL("https://sync.test/v1/vault") })).error, "signature");
  assert.equal((await state(tv, { signed: new URL("https://sync-test-copy.test/v1/state") })).error, "signature");
  const other = await device();
  assert.equal((await ask(other, "POST", "/v1/devices", { signKey: tv.signKey }, { token: await login("ann") })).error, "signature");
});

test("a Nuvio login alone reads nothing", async () => {
  const tv = await start();
  await save(tv, "shared", 0, 1, "locked");
  const thief = await join();
  assert.equal(thief.asked.status, 200);
  for (const [m, p] of [["GET", "/v1/state"], ["GET", "/v1/records/shared"], ["PUT", "/v1/records/shared"], ["DELETE", "/v1/vault"], ["POST", "/v1/keep"], ["POST", "/v1/key"], ["PUT", "/v1/code"], ["PUT", `/v1/devices/${thief.id}/key`]])
    assert.equal((await ask(thief, m, p, m === "GET" ? undefined : {})).error, "not-now", p);
  assert.equal((await ask(thief, "POST", "/v1/join/code", { codeProof: await proof("guess") })).error, "wrong-code");
  assert.equal((await ask(thief, "POST", "/v1/join/finish", { keyProof: await proof("guess") })).error, "wrong-key");
});

test("TV to TV: each message once and in order, then the key", async () => {
  const tv = await start(), next = await join("ann", "commit");
  assert.equal((await ask(next, "PUT", "/v1/join/reveal", { reveal: "early" })).error, "not-now");
  assert.deepEqual((await ask(tv, "GET", "/v1/state")).waiting, [{ id: next.id, hello: "commit", reveal: null }]);
  const answer = (reply) => ask(tv, "PUT", `/v1/devices/${next.id}/reply`, { reply });
  assert.equal((await answer("mine")).status, 200);
  assert.equal((await answer("changed")).error, "not-now");
  assert.equal((await ask(next, "GET", "/v1/join")).reply, "mine");
  assert.equal((await ask(next, "PUT", "/v1/join/reveal", { reveal: "opened" })).status, 200);
  assert.equal((await ask(next, "PUT", "/v1/join/reveal", { reveal: "again" })).error, "not-now");
  assert.equal((await ask(tv, "GET", "/v1/state")).waiting[0].reveal, "opened");
  assert.equal((await ask(tv, "PUT", `/v1/devices/${next.id}/key`, { key: "sealed" })).status, 200);
  assert.equal((await ask(next, "GET", "/v1/join")).key, "sealed");
  assert.equal((await ask(next, "POST", "/v1/join/finish", { keyProof: await proof("key1") })).status, 200);
  const after = await ask(next, "GET", "/v1/state");
  assert.deepEqual([after.status, after.waiting, after.key], [200, [], null]);
});

test("the recovery code brings the key back, and a new code ends the old one", async () => {
  const tv = await start(), next = await join();
  assert.equal((await ask(next, "POST", "/v1/join/code", { codeProof: await proof("code1") })).wrappedKey, "wrapped1");
  assert.equal((await ask(tv, "PUT", "/v1/code", { epoch: 1, codeProof: await proof("code2"), wrappedKey: "wrapped2" })).status, 200);
  assert.equal((await ask(next, "POST", "/v1/join/code", { codeProof: await proof("code1") })).error, "wrong-code");
  assert.equal((await ask(next, "POST", "/v1/join/code", { codeProof: await proof("code2") })).wrappedKey, "wrapped2");
  const bare = await start("bob", { codeProof: undefined, wrappedKey: undefined });
  assert.equal((await ask(bare, "GET", "/v1/state")).hasCode, false);
});

test("waiting ends after ten minutes, by refusal, and at three at a time", async () => {
  const tv = await start();
  const all = [await join(), await join(), await join()];
  assert.equal((await join()).asked.error, "too-many-waiting");
  await ask(tv, "DELETE", "/v1/devices/" + all[0].id);
  assert.equal((await ask(all[0], "GET", "/v1/join")).error, "unknown-device");
  now += 11 * 60_000;
  assert.equal((await ask(all[1], "GET", "/v1/join")).error, "unknown-device");
  assert.equal((await join()).asked.status, 200);
  await ask(tv, "DELETE", "/v1/devices/" + tv.id); // refusing is only for waiting devices
  assert.equal((await ask(tv, "GET", "/v1/state")).status, 200);
});

test("a save from an old copy is refused, and the copy before is kept", async () => {
  const tv = await start();
  assert.equal((await save(tv, "shared", 0, 1, "one")).version, 1);
  assert.equal((await save(tv, "shared", 0, 1, "lost")).error, "changed");
  assert.equal((await save(tv, "shared", 1, 2, "two")).version, 2);
  assert.equal((await save(tv, "shared", 1, 3, "lost")).error, "changed");
  assert.equal((await save(tv, "shared", 2, 2, "same")).error, "bad-version");
  assert.equal((await save(tv, "shared", 2, 3, "wrongkey", 2)).error, "changed");
  assert.equal((await ask(tv, "GET", "/v1/records/shared")).body, "two");
  assert.equal((await ask(tv, "GET", "/v1/records/shared.previous")).body, "one");
  assert.equal((await ask(tv, "GET", "/v1/state")).change, 2);
  assert.equal((await save(tv, "device." + tv.id, 0, 1, "own")).status, 200);
});

test("names, sizes and plain text are checked", async () => {
  const tv = await start();
  assert.equal((await save(tv, "shared.previous", 0, 1, "x")).error, "bad-name");
  assert.equal((await save(tv, "device." + "x".repeat(22), 0, 1, "x")).error, "bad-name");
  assert.equal((await save(tv, "shared", 0, 1, '{"playlists":[]}')).error, "bad-body");
  assert.equal((await save(tv, "shared", 0, 1, "x".repeat(1_900_001))).error, "bad-body");
  assert.equal((await save(tv, "shared", 0, 1, "x".repeat(1_900_000))).status, 200);
  assert.equal((await save(tv, "device." + tv.id, 0, 1, "x".repeat(200_001))).error, "bad-body");
});

test("one account never reaches another's", async () => {
  const ann = await start("ann"), bob = await start("bob"), waiting = await join("ann", "commit");
  await save(ann, "shared", 0, 1, "anns");
  assert.equal((await ask(bob, "GET", "/v1/records/shared")).error, "nothing-saved");
  assert.equal((await save(bob, "device." + ann.id, 0, 1, "x")).error, "bad-name");
  assert.equal((await ask(bob, "PUT", `/v1/devices/${waiting.id}/key`, { key: "bobs" })).error, "not-now");
  await ask(bob, "DELETE", "/v1/devices/" + waiting.id);
  assert.equal((await ask(waiting, "GET", "/v1/join")).status, 200);
  await ask(bob, "DELETE", "/v1/vault");
  assert.equal((await ask(ann, "GET", "/v1/records/shared")).status, 200);
});

test("taking a device out changes the key for everyone else, all or nothing", async () => {
  const tv = await start(), lost = await join(), stays = await join();
  for (const d of [lost, stays]) await ask(d, "POST", "/v1/join/finish", { keyProof: await proof("key1") });
  await save(tv, "shared", 0, 1, "old");
  await save(lost, "device." + lost.id, 0, 1, "own");
  const change = async (at, more = {}) => ask(tv, "POST", "/v1/key", {
    epoch: 1, change: at, keyProof: await proof("key2"), codeProof: await proof("code2"), wrappedKey: "wrapped2",
    keys: { [tv.id]: "forTv", [stays.id]: "forStays" }, records: [{ name: "shared", version: 2, body: "new" }], ...more,
  });
  const before = JSON.stringify(["vaults", "devices", "records"].map(rows));
  assert.equal((await change(1)).error, "changed");
  assert.equal((await change(2, { records: [{ name: "device." + lost.id, version: 2, body: "x" }] })).error, "bad-name");
  assert.equal(JSON.stringify(["vaults", "devices", "records"].map(rows)), before);
  assert.deepEqual([(await change(2)).epoch, (await change(2)).error], [2, "changed"]);
  assert.equal((await ask(lost, "GET", "/v1/state")).error, "unknown-device");
  const seen = await ask(stays, "GET", "/v1/state");
  assert.deepEqual([seen.epoch, seen.key, seen.records], [2, "forStays", [{ name: "shared", version: 2, epoch: 2 }]]);
  assert.equal((await save(stays, "shared", 2, 3, "oldkey", 1)).error, "changed");
  const again = await join();
  assert.equal((await ask(again, "POST", "/v1/join/finish", { keyProof: await proof("key1") })).error, "wrong-key");
});

test("Start Over waits seven days, and the old devices can take it back", async () => {
  const old = await start();
  await save(old, "shared", 0, 1, "years");
  assert.equal((await start()).made.error, "already-saved");
  const thief = await start("ann", { startOver: true });
  assert.equal(thief.made.status, 200);
  assert.equal((await ask(old, "GET", "/v1/state")).eraseAt, now + 7 * DAY);
  now += 6 * DAY;
  await worker.scheduled({}, env, { waitUntil: (p) => p });
  await ask(old, "POST", "/v1/keep", {});
  assert.equal((await ask(old, "GET", "/v1/state")).eraseAt, null);
  now += 8 * DAY;
  let swept;
  await worker.scheduled({}, env, { waitUntil: (p) => { swept = p; } });
  await swept;
  assert.equal((await ask(thief, "GET", "/v1/state")).error, "unknown-device");
  assert.equal((await ask(old, "GET", "/v1/records/shared")).body, "years");
});

test("Start Over erases for good after seven days, and can't be repeated without end", async () => {
  const old = await start();
  await save(old, "shared", 0, 1, "gone");
  for (let i = 0; i < 3; i++) assert.equal((await start("ann", { startOver: true })).made.status, 200);
  assert.equal((await start("ann", { startOver: true })).made.error, "too-many-start-overs");
  now += 8 * DAY;
  let swept;
  await worker.scheduled({}, env, { waitUntil: (p) => { swept = p; } });
  await swept;
  assert.deepEqual([rows("vaults").length, rows("devices").length, rows("records").length], [1, 1, 0]);
});

test("Delete Saved Setup leaves nothing", async () => {
  const tv = await start();
  await save(tv, "shared", 0, 1, "one");
  await save(tv, "shared", 1, 2, "two");
  await join();
  assert.equal((await ask(tv, "DELETE", "/v1/vault")).status, 200);
  assert.deepEqual(["vaults", "devices", "records"].flatMap(rows), []);
});

test("only our app is let in, with the old key and the new one while it changes", async () => {
  env.APP_KEYS = "old-key, new-key";
  const from = (key) => worker.fetch(new Request("https://sync.test/v1/state", { headers: key ? { "x-app": key } : {} }), env).then((r) => r.json());
  for (const key of [undefined, "other", "old-key, new-key"]) assert.equal((await from(key)).error, "app");
  for (const key of ["old-key", "new-key"]) assert.equal((await from(key)).error, "unknown-device");
});

test("a device that leaves is out, and the others keep the setup", async () => {
  const tv = await start();
  await save(tv, "shared", 0, 1, "one");
  const phone = await join();
  await ask(phone, "POST", "/v1/join/finish", { keyProof: await proof("key1") });
  await save(phone, "device." + phone.id, 0, 1, "mine");
  assert.equal((await ask(phone, "POST", "/v1/leave", {})).status, 200);
  assert.equal((await ask(phone, "GET", "/v1/state")).error, "unknown-device");
  assert.deepEqual((await ask(tv, "GET", "/v1/state")).records, [{ name: "shared", version: 1, epoch: 1 }]);
});

test("floods are turned away, and strange requests answered plainly", async () => {
  const tv = await start();
  env.LIMIT = { limit: async () => ({ success: false }) };
  assert.equal((await ask(tv, "GET", "/v1/state")).status, 429);
  delete env.LIMIT;
  assert.equal((await ask(tv, "GET", "/v1/other")).status, 404);
  const r = await worker.fetch(new Request("https://sync.test/v1/vaults", { method: "POST", body: "[1" }), env);
  assert.equal(r.status, 400);
});
