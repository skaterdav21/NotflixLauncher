// The last good copy of the public files, kept so they still answer when their own address doesn't.
const SOURCES = {
  nuvioone: "https://raw.githubusercontent.com/zoga2o3-ops/nuvioone-sports-data/data/",
  npi: "https://raw.githubusercontent.com/homelessbrian/nuvio-data/main/",
};
const ALWAYS = ["nuvioone/wrestling.json", "npi/wrestling.json", "nuvioone/colors.json", "nuvioone/sportsdb/index.json"];
/** Each league file is looked at once a day: the free plan's 1,000 saves a day are shared with everything else in the account. */
const ROUNDS = 24;

const address = (name) => SOURCES[name.slice(0, name.indexOf("/"))] + name.slice(name.indexOf("/") + 1);

async function ask(name, etag) {
  const headers = { accept: "application/json", "user-agent": "nuvio-launcher-sports" };
  if (etag) headers["if-none-match"] = etag;
  try {
    return await fetch(address(name), { headers, signal: AbortSignal.timeout(8000) });
  } catch {
    return null;
  }
}

/** The saved copy: { body, savedAt, etag, size }, or null. Without [withBody], only what's known about it. */
export async function readCopy(name, env, withBody = true) {
  const { value, metadata } = await env.COPIES.getWithMetadata(name, withBody ? "arrayBuffer" : "stream");
  if (!value) return null;
  if (!withBody) await value.cancel?.();
  return { ...metadata, body: withBody ? value : undefined };
}

/** [name] from its own address, else the saved copy; { missing } when the source says there is no such file; null when nothing has it. */
export async function throughCopy(name, env) {
  const response = await ask(name);
  if (response?.ok) return { body: await response.arrayBuffer() };
  const saved = await readCopy(name, env);
  if (saved) return { body: saved.body, savedAt: saved.savedAt };
  return response?.status === 404 ? { missing: true } : null;
}

/** Whether [body] is safe to keep in place of a copy of [oldSize]: JSON, and not suddenly almost empty. */
export function worthKeeping(body, oldSize) {
  if (body.byteLength < 20) return false;
  const bytes = new Uint8Array(body);
  let end = bytes.length - 1;
  while (end > 0 && bytes[end] <= 32) end--;
  if (bytes[0] !== 123 || bytes[end] !== 125) return false;
  return !oldSize || body.byteLength > oldSize / 5;
}

async function refresh(name, env, now) {
  const saved = await readCopy(name, env, false);
  const response = await ask(name, saved?.etag);
  if (!response?.ok) return;
  const body = await response.arrayBuffer();
  if (!worthKeeping(body, saved?.size)) return console.warn("kept the old copy of", name);
  await env.COPIES.put(name, body, {
    metadata: { savedAt: now, etag: response.headers.get("etag"), size: body.byteLength },
  });
}

/** The names to look at in the round at [now]: the main files, and one day's share of the leagues in [index]. */
export function round(index, now) {
  const turn = Math.floor(now / 3_600_000) % ROUNDS;
  const leagues = (index?.leagues ?? []).map((l) => String(l.id)).filter((id) => /^\d{1,9}$/.test(id));
  return [...ALWAYS, ...leagues.filter((_, i) => i % ROUNDS === turn).map((id) => `nuvioone/sportsdb/${id}.json`)].slice(0, 45);
}

export async function refreshCopies(env, now) {
  const index = await env.COPIES.get("nuvioone/sportsdb/index.json", "json").catch(() => null);
  const names = round(index, now);
  for (let i = 0; i < names.length; i += 5) {
    await Promise.all(names.slice(i, i + 5).map((n) => refresh(n, env, now).catch((e) => console.error(n, e?.message))));
  }
}
