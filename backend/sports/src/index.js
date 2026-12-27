// The Nuvio Launcher's own sports backend: a spare for the public files the app reads first (see README.md).
import { readCopy, refreshCopies, throughCopy } from "./copies.js";
import { scoreboards } from "./espn.js";
import { tsdbCall, tsdbOn, tvListings, wrestling as tsdbWrestling } from "./sportsdb.js";
import { mergeWrestling } from "./wrestling.js";

const json = (body, status = 200, seconds = 300, more = {}) =>
  new Response(typeof body === "string" || body instanceof ArrayBuffer ? body : JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": `public, max-age=${seconds}`, ...more },
  });
const missing = () => json({ error: "not here" }, 404, 3600);
const down = () => json({ error: "no source answered" }, 503, 30);

/** What answers [path], or null when it isn't one of ours. */
async function answer(path, search, env, now) {
  if (path === "health") return json(await health(env, now), 200, 60);
  if (path === "v1/wrestling.json") {
    const [one, npi, own] = await Promise.all([
      throughCopy("nuvioone/wrestling.json", env, now),
      throughCopy("npi/wrestling.json", env, now),
      tsdbOn(env) ? tsdbWrestling(env).catch(() => null) : null,
    ]);
    const merged = mergeWrestling([one, npi, own].map((f) => f && parse(f.body ?? f)), now);
    return merged ? json(merged, 200, 1800) : down();
  }
  const espn = /^v1\/espn\/([A-Za-z0-9_]+)\.json$/.exec(path);
  if (espn) {
    const body = await scoreboards(espn[1], now);
    return body === undefined ? missing() : body ? json(body, 200, 60) : down();
  }
  if (path === "v1/sportsdb/tv.json") return tsdbOn(env) ? json(await tvListings(env, now), 200, 3600) : missing();
  const call = /^v1\/tsdb\/([a-z_]+\.php)$/.exec(path);
  if (call) {
    const body = tsdbOn(env) ? await tsdbCall(call[1], search, env) : undefined;
    return body === undefined ? missing() : body ? json(body, 200, 86400) : down();
  }
  if (/^v1\/(colors|rugby-live|sportsdb\/index|sportsdb\/\d{1,9})\.json$/.test(path)) {
    const file = await throughCopy("nuvioone/" + path.slice(3), env, now);
    if (!file) return down();
    if (file.missing) return missing();
    return json(file.body, 200, path.includes("rugby") ? 60 : 300, file.savedAt ? { "x-saved-at": new Date(file.savedAt).toISOString() } : {});
  }
  return null;
}

const parse = (body) => {
  try {
    return typeof body === "string" ? JSON.parse(body) : body instanceof ArrayBuffer ? JSON.parse(new TextDecoder().decode(body)) : body;
  } catch {
    return null;
  }
};

async function health(env, now) {
  const copies = {};
  for (const name of ["nuvioone/wrestling.json", "npi/wrestling.json", "nuvioone/colors.json", "nuvioone/sportsdb/index.json"]) {
    const saved = await readCopy(name, env, false);
    copies[name] = saved ? Math.round((now - saved.savedAt) / 60_000) + " min ago" : "none";
  }
  return { ok: true, theSportsDb: tsdbOn(env) ? "on" : "off", copiesSaved: copies };
}

export default {
  async fetch(request, env, ctx) {
    if (request.method !== "GET" && request.method !== "HEAD") return json({ error: "read only" }, 405, 60);
    const url = new URL(request.url);
    const key = new Request(url.origin + url.pathname + url.search);
    const cache = globalThis.caches?.default;
    const kept = await cache?.match(key);
    if (kept) return kept;
    let response;
    try {
      response = (await answer(url.pathname.slice(1), url.searchParams, env, Date.now())) ?? missing();
    } catch (error) {
      console.error(url.pathname, error?.message);
      response = down();
    }
    if (cache && response.status !== 503) ctx.waitUntil(cache.put(key, response.clone()));
    return response;
  },
  async scheduled(_event, env, ctx) {
    ctx.waitUntil(refreshCopies(env, Date.now()));
  },
};
