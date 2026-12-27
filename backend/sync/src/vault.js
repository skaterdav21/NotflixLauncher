// What is stored and who gets it. Every text a device sends is passed on as it came; none of it can be read here.
import { randomId, Refused, sha256 } from "./auth.js";

const DAY_MS = 86_400_000;
const JOIN_MS = 10 * 60_000;
const ERASE_AFTER_MS = 7 * DAY_MS;
const MAX_WAITING = 3;
const MAX_DEVICES = 20;
const MAX_VAULTS = 4;
const MAX_BODY = 1_900_000; // D1 holds 2 MB in a row
const MAX_DEVICE_BODY = 200_000;
const MAX_MESSAGE = 2_000;

const bad = (what) => new Refused(400, "bad-" + what);
const base64 = (value, max, what) => {
  if (typeof value !== "string" || !value || value.length > max || !/^[\w-]+$/.test(value)) throw bad(what);
  return value;
};
/** An uncompressed P-256 point: 65 bytes. */
export const publicKey = (value) => {
  if (typeof value !== "string" || !/^B[\w-]{86}$/.test(value)) throw bad("signKey");
  return value;
};
/** 32 bytes only someone with the key (or the recovery code) can make. Only its hash is kept. */
const proof = (value, what) => {
  if (typeof value !== "string" || !/^[\w-]{43}$/.test(value)) throw bad(what);
  return sha256(value);
};
const whole = (value, what) => {
  if (!Number.isSafeInteger(value) || value < 0) throw bad(what);
  return value;
};
/** "shared", "devices", or one device's own "device.<id>". The copy before the last "shared" is made here. */
const RECORD = /^(shared|devices|device\.[\w-]{22})$/;
const recordBody = (name, value) => base64(value, name.startsWith("device.") ? MAX_DEVICE_BODY : MAX_BODY, "body");

export const findDevice = (db, id, now) =>
  db.prepare("SELECT * FROM devices WHERE id = ? AND (joined = 1 OR expires_at > ?)").bind(id ?? "", now).first();
const vaultOf = (ask) => db1(ask, "SELECT * FROM vaults WHERE id = ?", ask.device.vault);
const db1 = (ask, sql, ...values) => ask.db.prepare(sql).bind(...values).first();
const count = async (ask, sql, ...values) => (await db1(ask, "SELECT count(*) AS n FROM " + sql, ...values)).n;

// ---------------------------------------------------------------- a new device, with a Nuvio login

/** Puts a device in the queue for approval. 404: this account has nothing saved, so it can start. */
export async function askToJoin(ask) {
  const saved = await db1(ask, "SELECT id FROM vaults WHERE owner = ? AND current = 1", ask.owner);
  if (!saved) throw new Refused(404, "nothing-saved");
  const hello = ask.body.hello == null ? null : base64(ask.body.hello, MAX_MESSAGE, "hello");
  const id = randomId();
  const made = await ask.db.prepare(
    `INSERT INTO devices (id, vault, sign_key, joined, expires_at, hello) SELECT ?, ?, ?, 0, ?, ?
     WHERE (SELECT count(*) FROM devices WHERE vault = ? AND joined = 0 AND expires_at > ?) < ?`
  ).bind(id, saved.id, ask.body.signKey, ask.now + JOIN_MS, hello, saved.id, ask.now, MAX_WAITING).run();
  if (!made.meta.changes) throw new Refused(429, "too-many-waiting");
  return { device: id, expiresAt: ask.now + JOIN_MS };
}

/** The account's first device. With startOver, the copy it replaces is erased in seven days unless its devices keep it. */
export async function createVault(ask) {
  const keyCheck = await proof(ask.body.keyProof, "keyProof");
  const code = await codeOf(ask.body);
  const saved = await db1(ask, "SELECT id FROM vaults WHERE owner = ? AND current = 1", ask.owner);
  if (saved && ask.body.startOver !== true) throw new Refused(409, "already-saved");
  if ((await count(ask, "vaults WHERE owner = ?", ask.owner)) >= MAX_VAULTS) throw new Refused(429, "too-many-start-overs");
  const vault = randomId(), device = randomId();
  const steps = [
    ask.db.prepare(
      `INSERT INTO vaults (id, owner, current, epoch, change, key_check, code_check, wrapped_key) VALUES (?, ?, 1, 1, 0, ?, ?, ?)`
    ).bind(vault, ask.owner, keyCheck, code.check, code.wrapped),
    ask.db.prepare("INSERT INTO devices (id, vault, sign_key, joined, seen_day) VALUES (?, ?, ?, 1, ?)").bind(device, vault, ask.body.signKey, day(ask)),
  ];
  if (saved) steps.unshift(ask.db.prepare("UPDATE vaults SET current = 0, erase_at = ? WHERE id = ?").bind(ask.now + ERASE_AFTER_MS, saved.id));
  await onlyOneCurrent(ask.db.batch(steps));
  return { device, epoch: 1, change: 0 };
}

/** Two devices can start at the same moment; the database lets one through. */
const onlyOneCurrent = (work) => work.catch((error) => {
  if (/UNIQUE/.test(error?.message)) throw new Refused(409, "already-saved");
  throw error;
});

async function codeOf(body) {
  if (body.codeProof == null && body.wrappedKey == null) return { check: null, wrapped: null };
  return { check: await proof(body.codeProof, "codeProof"), wrapped: base64(body.wrappedKey, MAX_MESSAGE, "wrappedKey") };
}

// ---------------------------------------------------------------- waiting to be approved

export async function joinState({ device }) {
  return { reply: device.reply, key: device.sealed, expiresAt: device.expires_at };
}

/** Only after the other side answered: the matching number is worth nothing if either could be chosen last. */
export async function reveal(ask) {
  const set = await ask.db.prepare("UPDATE devices SET reveal = ? WHERE id = ? AND joined = 0 AND reply IS NOT NULL AND reveal IS NULL")
    .bind(base64(ask.body.reveal, MAX_MESSAGE, "reveal"), ask.device.id).run();
  if (!set.meta.changes) throw new Refused(409, "not-now");
  return {};
}

/** The key as it was locked with the recovery code, for someone who has the code. */
export async function openWithCode(ask) {
  const check = await proof(ask.body.codeProof, "codeProof");
  const vault = await vaultOf(ask);
  if (!vault?.code_check || vault.code_check !== check) throw new Refused(403, "wrong-code");
  return { wrappedKey: vault.wrapped_key, epoch: vault.epoch };
}

/** The device has the key: it's in, and may read what is saved. */
export async function finishJoin(ask) {
  const check = await proof(ask.body.keyProof, "keyProof");
  const done = await ask.db.prepare(
    `UPDATE devices SET joined = 1, expires_at = NULL, hello = NULL, reply = NULL, reveal = NULL, sealed = NULL, seen_day = ?
     WHERE id = ? AND joined = 0 AND EXISTS (SELECT 1 FROM vaults WHERE id = devices.vault AND key_check = ?)
       AND (SELECT count(*) FROM devices d WHERE d.vault = devices.vault AND d.joined = 1) < ?`
  ).bind(day(ask), ask.device.id, check, MAX_DEVICES).run();
  if (done.meta.changes) return {};
  if ((await count(ask, "devices WHERE vault = ? AND joined = 1", ask.device.vault)) >= MAX_DEVICES) throw new Refused(409, "too-many-devices");
  throw new Refused(403, "wrong-key");
}

// ---------------------------------------------------------------- a device that is in

const day = (ask) => Math.floor(ask.now / DAY_MS);

/** What the regular check asks: what changed, who is waiting, and a new key when another device changed it. */
export async function state(ask) {
  const { db, device, now } = ask;
  const [vaults, records, waiting] = await db.batch([
    db.prepare("SELECT epoch, change, current, erase_at, code_check IS NOT NULL AS code FROM vaults WHERE id = ?").bind(device.vault),
    db.prepare("SELECT name, version, epoch FROM records WHERE vault = ?").bind(device.vault),
    db.prepare("SELECT id, hello, reveal FROM devices WHERE vault = ? AND joined = 0 AND expires_at > ?").bind(device.vault, now),
  ]);
  if (device.seen_day !== day(ask)) await db.prepare("UPDATE devices SET seen_day = ? WHERE id = ?").bind(day(ask), device.id).run();
  const vault = vaults.results[0];
  return {
    epoch: vault.epoch,
    change: vault.change,
    hasCode: !!vault.code,
    eraseAt: vault.current ? null : vault.erase_at,
    records: records.results,
    waiting: waiting.results,
    key: device.sealed_epoch === vault.epoch ? device.sealed : null,
  };
}

const waitingDevice = (ask) => [ask.name, ask.device.vault, ask.now];
const WAITING = "id = ? AND vault = ? AND joined = 0 AND expires_at > ?";
async function forWaiting(ask, set, value, also = "") {
  const done = await ask.db.prepare(`UPDATE devices SET ${set} WHERE ${WAITING}${also}`).bind(value, ...waitingDevice(ask)).run();
  if (!done.meta.changes) throw new Refused(409, "not-now");
  return {};
}
export const reply = (ask) => forWaiting(ask, "reply = ?", base64(ask.body.reply, MAX_MESSAGE, "reply"), " AND hello IS NOT NULL AND reply IS NULL");
export const approve = (ask) => forWaiting(ask, "sealed = ?", base64(ask.body.key, MAX_MESSAGE, "key"), " AND sealed IS NULL");
export async function refuse(ask) {
  await ask.db.prepare(`DELETE FROM devices WHERE ${WAITING}`).bind(...waitingDevice(ask)).run();
  return {};
}

export async function readRecord(ask) {
  const saved = await db1(ask, "SELECT version, epoch, body FROM records WHERE vault = ? AND name = ?", ask.device.vault, ask.name);
  if (!saved) throw new Refused(404, "nothing-saved");
  return saved;
}

/** Saves over version [from] (0: nothing there). 409 when another device saved, or changed the key, since. */
export async function saveRecord(ask) {
  const { db, name, device, body } = ask;
  if (!RECORD.test(name)) throw bad("name");
  if (name.startsWith("device.") && !(await db1(ask, "SELECT id FROM devices WHERE id = ? AND vault = ? AND joined = 1", name.slice(7), device.vault))) throw bad("name");
  const text = recordBody(name, body.body);
  const from = whole(body.from, "from"), version = whole(body.version, "version"), epoch = whole(body.epoch, "epoch");
  if (version <= from) throw bad("version");
  // Each step has the same condition, and the save itself comes last.
  const open = `EXISTS (SELECT 1 FROM vaults WHERE id = ?1 AND epoch = ?2)
    AND coalesce((SELECT version FROM records WHERE vault = ?1 AND name = ?3), 0) = ?4`;
  const steps = [db.prepare(`UPDATE vaults SET change = change + 1 WHERE id = ?1 AND ${open}`).bind(device.vault, epoch, name, from)];
  if (name === "shared") steps.push(db.prepare(
    `INSERT OR REPLACE INTO records (vault, name, version, epoch, body)
     SELECT vault, 'shared.previous', version, epoch, body FROM records WHERE vault = ?1 AND name = ?3 AND ${open}`
  ).bind(device.vault, epoch, name, from));
  steps.push(db.prepare(
    `INSERT OR REPLACE INTO records (vault, name, version, epoch, body) SELECT ?1, ?3, ?5, ?2, ?6 WHERE ${open}`
  ).bind(device.vault, epoch, name, from, version, text));
  const done = await db.batch(steps);
  if (!done.at(-1).meta.changes) throw new Refused(409, "changed");
  return { version };
}

/** A recovery code, or a new one: the old one stops working. */
export async function setCode(ask) {
  const code = await codeOf(ask.body);
  if (!code.check) throw bad("codeProof");
  const done = await ask.db.prepare("UPDATE vaults SET code_check = ?, wrapped_key = ? WHERE id = ? AND epoch = ?")
    .bind(code.check, code.wrapped, ask.device.vault, whole(ask.body.epoch, "epoch")).run();
  if (!done.meta.changes) throw new Refused(409, "changed");
  return {};
}

/**
 * Takes devices out by changing the key: everything comes locked anew, with the new key sealed for each device that
 * stays. All of it happens or none, and only if nothing was saved since [change].
 */
export async function changeKey(ask) {
  const { db, device, body } = ask;
  const epoch = whole(body.epoch, "epoch"), change = whole(body.change, "change");
  const keyCheck = await proof(body.keyProof, "keyProof");
  const code = await codeOf(body);
  if (!body.keys || typeof body.keys !== "object" || !Array.isArray(body.records)) throw bad("keys");
  const staying = Object.entries(body.keys).map(([id, key]) => [id, base64(key, MAX_MESSAGE, "keys")]);
  if (staying.length > MAX_DEVICES || body.records.length > MAX_DEVICES + 3) throw bad("keys");
  const ids = new Set([device.id, ...staying.map(([id]) => id)]);
  const records = body.records.map((r) => {
    const name = r?.name;
    if (typeof name !== "string" || !(RECORD.test(name) || name === "shared.previous")) throw bad("name");
    if (name.startsWith("device.") && !ids.has(name.slice(7))) throw bad("name");
    return [name, whole(r.version, "version"), recordBody(name, r.body)];
  });
  const mark = randomId();
  const mine = "EXISTS (SELECT 1 FROM vaults WHERE id = ?1 AND rotation = ?2)";
  const done = await db.batch([
    db.prepare(
      `UPDATE vaults SET epoch = epoch + 1, change = change + 1, rotation = ?2, key_check = ?3, code_check = ?4, wrapped_key = ?5
       WHERE id = ?1 AND epoch = ?6 AND change = ?7`
    ).bind(device.vault, mark, keyCheck, code.check, code.wrapped, epoch, change),
    // Waiting devices go too: what they were given opens nothing now.
    db.prepare(`DELETE FROM devices WHERE vault = ?1 AND ${mine} AND id NOT IN (SELECT value FROM json_each(?3))`).bind(device.vault, mark, JSON.stringify([...ids])),
    ...staying.map(([id, key]) =>
      db.prepare(`UPDATE devices SET sealed = ?3, sealed_epoch = ?4 WHERE vault = ?1 AND id = ?5 AND ${mine}`).bind(device.vault, mark, key, epoch + 1, id)),
    db.prepare(`DELETE FROM records WHERE vault = ?1 AND ${mine}`).bind(device.vault, mark),
    ...records.map(([name, version, text]) =>
      db.prepare(`INSERT INTO records (vault, name, version, epoch, body) SELECT ?1, ?3, ?4, ?5, ?6 WHERE ${mine}`).bind(device.vault, mark, name, version, epoch + 1, text)),
  ]);
  if (!done[0].meta.changes) throw new Refused(409, "changed");
  return { epoch: epoch + 1, change: change + 1 };
}

/** Someone started over with this account: one of the replaced copy's own devices takes that back. */
export async function keep(ask) {
  const vault = await vaultOf(ask);
  if (vault.current) return {};
  await onlyOneCurrent(ask.db.batch([
    ask.db.prepare("UPDATE vaults SET current = 0, erase_at = ? WHERE owner = ? AND current = 1").bind(ask.now + ERASE_AFTER_MS, vault.owner),
    ask.db.prepare("UPDATE vaults SET current = 1, erase_at = NULL WHERE id = ?").bind(vault.id),
  ]));
  return {};
}

/** A device stops syncing. The saved copy stays for the others, or for the recovery code. */
export async function leave(ask) {
  const { db, device } = ask;
  await db.batch([
    db.prepare("DELETE FROM records WHERE vault = ? AND name = ?").bind(device.vault, "device." + device.id),
    db.prepare("DELETE FROM devices WHERE id = ?").bind(device.id),
  ]);
  return {};
}

const eraseSteps = (db, where, ...values) => [
  db.prepare(`DELETE FROM records WHERE vault IN (SELECT id FROM vaults WHERE ${where})`).bind(...values),
  db.prepare(`DELETE FROM devices WHERE vault IN (SELECT id FROM vaults WHERE ${where})`).bind(...values),
  db.prepare(`DELETE FROM vaults WHERE ${where}`).bind(...values),
];
export async function erase(ask) {
  await ask.db.batch(eraseSteps(ask.db, "id = ?", ask.device.vault));
  return {};
}

/** Once an hour: replaced copies past their seven days, and devices nobody approved. */
export const sweep = (db, now) => db.batch([
  ...eraseSteps(db, "erase_at IS NOT NULL AND erase_at < ?", now),
  db.prepare("DELETE FROM devices WHERE expires_at IS NOT NULL AND expires_at < ?").bind(now),
]);
