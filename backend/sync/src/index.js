// Setup Sync's server. It keeps what a person saves, locked on their own device, and can't open it (see README.md).
import { checkSignature, nuvioOwner, Refused, sha256 } from "./auth.js";
import * as vault from "./vault.js";

const MAX_REQUEST = 8_000_000;

const answer = (body, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });

/** [limiter] is missing in the tests. */
async function limit(limiter, key) {
  if (limiter && !(await limiter.limit({ key })).success) throw new Refused(429, "too-many");
}

// Who may ask: "login" also needs a Nuvio login, "waiting" is a device not approved yet, "joined" one that is.
const routes = [
  ["POST", /^\/v1\/devices$/, "login", vault.askToJoin],
  ["POST", /^\/v1\/vaults$/, "login", vault.createVault],
  ["GET", /^\/v1\/join$/, "waiting", vault.joinState],
  ["PUT", /^\/v1\/join\/reveal$/, "waiting", vault.reveal],
  ["POST", /^\/v1\/join\/code$/, "waiting", vault.openWithCode],
  ["POST", /^\/v1\/join\/finish$/, "waiting", vault.finishJoin],
  ["GET", /^\/v1\/state$/, "joined", vault.state],
  ["PUT", /^\/v1\/devices\/([\w-]{22})\/reply$/, "joined", vault.reply],
  ["PUT", /^\/v1\/devices\/([\w-]{22})\/key$/, "joined", vault.approve],
  ["DELETE", /^\/v1\/devices\/([\w-]{22})$/, "joined", vault.refuse],
  ["GET", /^\/v1\/records\/([\w.-]{1,64})$/, "joined", vault.readRecord],
  ["PUT", /^\/v1\/records\/([\w.-]{1,64})$/, "joined", vault.saveRecord],
  ["PUT", /^\/v1\/code$/, "joined", vault.setCode],
  ["POST", /^\/v1\/key$/, "joined", vault.changeKey],
  ["POST", /^\/v1\/keep$/, "joined", vault.keep],
  ["POST", /^\/v1\/leave$/, "joined", vault.leave],
  ["DELETE", /^\/v1\/vault$/, "joined", vault.erase],
];

/** Whether our app is asking. It keeps other apps from using this server; it protects nobody's data, as it is in every APK. */
async function ourApp(request, env) {
  const keys = (env.APP_KEYS ?? "").split(",").map((k) => k.trim()).filter(Boolean);
  if (!keys.length) return true;
  const given = await sha256(request.headers.get("x-app") ?? "");
  return (await Promise.all(keys.map(sha256))).includes(given);
}

async function handle(request, env, now) {
  const url = new URL(request.url);
  const route = routes.find(([method, path]) => method === request.method && path.test(url.pathname));
  if (!route) throw new Refused(404, "not-here");
  const [, path, who, action] = route;
  if (!(await ourApp(request, env))) throw new Refused(403, "app");
  if (Number(request.headers.get("content-length") ?? 0) > MAX_REQUEST) throw new Refused(413, "too-big");
  // The address is only counted, by Cloudflare, to stop floods. It isn't kept.
  await limit(who === "login" ? env.LOGIN_LIMIT : env.LIMIT, request.headers.get("cf-connecting-ip") ?? "unknown");
  const text = await request.text();
  if (text.length > MAX_REQUEST) throw new Refused(413, "too-big");
  let body = {};
  if (text) {
    try {
      body = JSON.parse(text);
    } catch {
      throw new Refused(400, "not-json");
    }
    if (!body || typeof body !== "object" || Array.isArray(body)) throw new Refused(400, "not-json");
  }
  const ask = { db: env.DB, now, body, name: path.exec(url.pathname)[1] };
  if (who === "login") {
    // A new device signs too, so nobody can add a key they don't hold.
    await checkSignature(request, url, text, vault.publicKey(body.signKey), now);
    ask.owner = await nuvioOwner(request, env, now);
  } else {
    ask.device = await vault.findDevice(env.DB, request.headers.get("x-device"), now);
    if (!ask.device) throw new Refused(401, "unknown-device");
    await checkSignature(request, url, text, ask.device.sign_key, now);
    await limit(env.LIMIT, ask.device.id); // and each device, wherever it asks from
    if (ask.device.joined !== (who === "joined" ? 1 : 0)) throw new Refused(403, "not-now");
  }
  return answer(await action(ask));
}

export default {
  async fetch(request, env) {
    try {
      return await handle(request, env, Date.now());
    } catch (error) {
      if (error instanceof Refused) return answer(error.body, error.status);
      console.error("failed", error?.message); // never the request: it can name a device or carry a login
      return answer({ error: "failed" }, 500);
    }
  },
  async scheduled(_event, env, ctx) {
    ctx.waitUntil(vault.sweep(env.DB, Date.now()));
  },
};
