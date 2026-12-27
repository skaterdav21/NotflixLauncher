// Who is asking: a Nuvio login (only to add a device or start over), or a device's own signature (everything else).
const text = new TextEncoder();
const ES256 = { name: "ECDSA", namedCurve: "P-256" };
const SIGN = { name: "ECDSA", hash: "SHA-256" };
/** How far a device's clock may be off. The answer to a refused request carries the right time. */
const CLOCK_MS = 5 * 60_000;

export class Refused extends Error {
  constructor(status, error, more = {}) {
    super(error);
    this.status = status;
    this.body = { error, ...more };
  }
}

export const toBase64 = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const fromBase64 = (value) => Uint8Array.from(atob(value.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
export const randomId = () => toBase64(crypto.getRandomValues(new Uint8Array(16)));
export const sha256 = async (value) => toBase64(await crypto.subtle.digest("SHA-256", text.encode(value)));

/** The Nuvio account's ID as it is stored: without [secret] it leads back to nobody. */
async function ownerOf(accountId, secret) {
  if (!secret || secret.length < 32) throw new Error("OWNER_SECRET is missing or too short");
  const key = await crypto.subtle.importKey("raw", text.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return toBase64(await crypto.subtle.sign("HMAC", key, text.encode(accountId)));
}

// Nuvio's public keys, kept an hour. A key we don't know is looked up again, at most once a minute.
let nuvioKeys = { at: 0, keys: new Map() };
export const forgetNuvioKeys = () => { nuvioKeys = { at: 0, keys: new Map() }; };

async function nuvioKey(kid, env, now) {
  const age = now - nuvioKeys.at;
  if (age > 3_600_000 || (!nuvioKeys.keys.has(kid) && age > 60_000)) {
    try {
      const response = await fetch(env.NUVIO_KEYS_URL);
      if (!response.ok) throw new Error("Nuvio's keys: " + response.status);
      const keys = new Map();
      for (const jwk of (await response.json()).keys) {
        if (jwk.kty !== "EC" || jwk.crv !== "P-256") continue;
        const { kty, crv, x, y } = jwk;
        keys.set(jwk.kid, await crypto.subtle.importKey("jwk", { kty, crv, x, y }, ES256, false, ["verify"]));
      }
      nuvioKeys = { at: now, keys };
    } catch {
      // The keys from before still work while Nuvio can't be reached.
      if (!nuvioKeys.keys.has(kid)) throw new Refused(503, "nuvio-unreachable");
    }
  }
  return nuvioKeys.keys.get(kid);
}

/** The scrambled owner behind the Nuvio login in [request]. The token itself is used here and nowhere else. */
export async function nuvioOwner(request, env, now) {
  const refused = new Refused(401, "nuvio-login");
  const parts = /^Bearer ([\w-]+)\.([\w-]+)\.([\w-]+)$/.exec(request.headers.get("authorization") ?? "");
  if (!parts) throw refused;
  let head, claims, signature;
  try {
    [head, claims] = [parts[1], parts[2]].map((p) => JSON.parse(new TextDecoder().decode(fromBase64(p))));
    signature = fromBase64(parts[3]);
  } catch {
    throw refused;
  }
  if (head?.alg !== "ES256" || typeof head.kid !== "string") throw refused;
  const key = await nuvioKey(head.kid, env, now);
  if (!key || !(await crypto.subtle.verify(SIGN, key, signature, text.encode(parts[1] + "." + parts[2])))) throw refused;
  const person = claims.aud === "authenticated" && claims.is_anonymous !== true && typeof claims.sub === "string" && claims.sub.length > 0;
  if (!person || !(claims.exp * 1000 > now)) throw refused;
  return ownerOf(claims.sub, env.OWNER_SECRET);
}

/** What a device signs: this server, the request, the time and the body, so none of them can be swapped. */
export const signedText = async (method, url, time, body) =>
  [url.host, method, url.pathname + url.search, time, await sha256(body)].join("\n");

/** Throws unless [signKey] (an uncompressed P-256 point) signed this request just now. */
export async function checkSignature(request, url, body, signKey, now) {
  const time = request.headers.get("x-time") ?? "";
  if (!/^\d{1,15}$/.test(time) || Math.abs(now - Number(time)) > CLOCK_MS) throw new Refused(401, "clock", { now });
  let good = false;
  try {
    const key = await crypto.subtle.importKey("raw", fromBase64(signKey), ES256, false, ["verify"]);
    const signature = fromBase64(request.headers.get("x-signature") ?? "");
    good = await crypto.subtle.verify(SIGN, key, signature, text.encode(await signedText(request.method, url, time, body)));
  } catch {
    // Not a key or not a signature: refused like a wrong one.
  }
  if (!good) throw new Refused(401, "signature");
}
