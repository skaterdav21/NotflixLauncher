// The server on this computer, with a pretend Nuvio, for SetupVaultServerTest (see README.md): node tools/serve.js [port]
import { createServer } from "node:http";
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { toBase64 } from "../src/auth.js";
import worker from "../src/index.js";

const ES256 = { name: "ECDSA", namedCurve: "P-256" };
const nuvio = await crypto.subtle.generateKey(ES256, true, ["sign", "verify"]);
const jwk = { ...(await crypto.subtle.exportKey("jwk", nuvio.publicKey)), kid: "k1" };
globalThis.fetch = async () => Response.json({ keys: [jwk] });

const db = new DatabaseSync(":memory:");
db.exec(readFileSync(new URL("../migrations/0001_start.sql", import.meta.url), "utf8"));
const prepare = (sql, values = []) => {
  const named = /\?\d/.test(sql) ? [Object.fromEntries(values.map((v, i) => ["?" + (i + 1), v]).filter(([k]) => sql.includes(k)))] : values;
  const now = () => {
    const s = db.prepare(sql);
    if (/^\s*SELECT/.test(sql)) return { results: s.all(...named), meta: { changes: 0 } };
    return { results: [], meta: { changes: Number(s.run(...named).changes) } };
  };
  return { run: async () => now(), now, first: async () => now().results[0] ?? null, bind: (...v) => prepare(sql, v) };
};
const batch = async (steps) => {
  db.exec("BEGIN");
  try {
    const done = steps.map((s) => s.now());
    db.exec("COMMIT");
    return done;
  } catch (e) {
    db.exec("ROLLBACK");
    throw e;
  }
};
const env = { DB: { prepare, batch }, NUVIO_KEYS_URL: "https://nuvio.test/jwks", OWNER_SECRET: "s".repeat(40), APP_KEYS: "test-app" };

const text = (o) => toBase64(new TextEncoder().encode(JSON.stringify(o)));
async function login(person) {
  const said = text({ alg: "ES256", kid: "k1" }) + "." + text({ sub: person, aud: "authenticated", exp: Date.now() / 1000 + 3600 });
  return said + "." + toBase64(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, nuvio.privateKey, new TextEncoder().encode(said)));
}

const port = Number(process.argv[2] ?? 8799);
createServer(async (q, a) => {
  const url = `http://${q.headers.host}${q.url}`;
  if (q.url.startsWith("/login/")) return a.end(await login(q.url.slice(7)));
  // Everything the server holds, for the test to look through.
  if (q.url === "/stored") return a.end(JSON.stringify(["vaults", "devices", "records"].map((t) => db.prepare("SELECT * FROM " + t).all())));
  const parts = [];
  for await (const p of q) parts.push(p);
  const r = await worker.fetch(new Request(url, { method: q.method, headers: q.headers, body: parts.length ? Buffer.concat(parts) : undefined }), env);
  a.writeHead(r.status, { "content-type": "application/json" });
  a.end(await r.text());
}).listen(port, "127.0.0.1", () => console.log("ready on " + port));
