import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";
import worker from "../src/index.js";
import { refreshCopies, round, worthKeeping } from "../src/copies.js";
import { easternDay } from "../src/espn.js";
import { mergeWrestling } from "../src/wrestling.js";

const bytes = (text) => new TextEncoder().encode(text).buffer;
function store() {
  const all = new Map();
  return {
    all,
    async getWithMetadata(name, type) {
      const v = all.get(name);
      return v ? { value: type === "stream" ? new Blob([v.value]).stream() : v.value, metadata: v.metadata } : { value: null, metadata: null };
    },
    async get(name) { return all.has(name) ? JSON.parse(new TextDecoder().decode(all.get(name).value)) : null; },
    async put(name, value, { metadata }) { all.set(name, { value, metadata }); },
  };
}
let env, asked, web;
beforeEach(() => {
  env = { COPIES: store(), TSDB_ON: "false" };
  asked = [];
  web = () => new Response("", { status: 500 });
  globalThis.fetch = async (url, init) => { asked.push(String(url)); return web(String(url), init); };
});
const get = (path) => worker.fetch(new Request("https://x.test/" + path), env, { waitUntil() {} });
const soon = new Date(Date.now() + 3 * 86_400_000).toISOString();
const show = (league, id) => ({ id, league, name: league + id, start: soon });

test("a file comes from its own address, and from the saved copy when that fails", async () => {
  web = () => new Response('{"leagues":[],"note":"fresh enough"}');
  assert.equal((await (await get("v1/sportsdb/118.json")).json()).note, "fresh enough");
  await env.COPIES.put("nuvioone/sportsdb/118.json", bytes('{"note":"saved"}'), { metadata: { savedAt: 1 } });
  web = () => { throw new Error("blocked"); };
  const saved = await get("v1/sportsdb/118.json");
  assert.equal((await saved.json()).note, "saved");
  assert.equal(saved.headers.get("x-saved-at"), "1970-01-01T00:00:00.001Z");
  assert.equal((await get("v1/sportsdb/119.json")).status, 503);
  web = () => new Response("", { status: 404 });
  assert.equal((await get("v1/sportsdb/119.json")).status, 404);
});

test("ESPN's three days are passed on as they came", async () => {
  web = () => new Response('{"events":[{"name":"A \\"quoted\\" game"}]}');
  const file = await (await get("v1/espn/football_nfl.json")).json();
  const today = easternDay(Date.now());
  assert.equal(Object.keys(file.days).length, 3);
  assert.equal(JSON.parse(file.days[today].raw).events[0].name, 'A "quoted" game');
  assert.ok(asked.every((u) => u.startsWith("https://site.api.espn.com/apis/site/v2/sports/football/nfl/scoreboard?dates=")));
  assert.equal(easternDay(Date.UTC(2026, 11, 25, 3)), "20261224");
});

test("only our own paths are answered, and nothing else is fetched", async () => {
  for (const path of ["", "v1/espn/toString.json", "v1/espn/nope.json", "v1/players/1.json", "v1/sportsdb/../x.json", "v1/tsdb/searchteams.php?t=A", "v1/sportsdb/tv.json"]) {
    assert.equal((await get(path)).status, 404, path);
  }
  assert.equal(asked.length, 0);
  assert.equal((await worker.fetch(new Request("https://x.test/health", { method: "POST" }), env, {})).status, 405);
});

test("each promotion's shows come from the source that has most of them", () => {
  const one = { leagues: [{ key: "wwe", badge: "one" }, { key: "aew", badge: "one" }], events: [show("wwe", 1), show("wwe", 2), show("tna", 1)] };
  const npi = { leagues: [{ key: "wwe", badge: "npi" }, { key: "aew", badge: "npi" }], events: [show("wwe", 9), show("aew", 1), show("boxing", 1)] };
  const merged = mergeWrestling([one, npi, null], Date.now());
  assert.deepEqual(merged.events.map((e) => e.name).sort(), ["aew1", "boxing1", "tna1", "wwe1", "wwe2"]);
  assert.deepEqual(merged.leagues.map((l) => l.badge), ["one", "npi"]);
  assert.equal(mergeWrestling([null, { events: [{ ...show("wwe", 1), start: "2020-01-01T00:00:00Z" }] }], Date.now()), null);
});

test("a round saves what changed, never an empty or broken file", async () => {
  const good = JSON.stringify({ leagues: Array.from({ length: 98 }, (_, i) => ({ id: String(i + 1) })) });
  web = (url, init) => init.headers["if-none-match"] === "same" ? new Response(null, { status: 304 }) : new Response(good, { headers: { etag: "same" } });
  await refreshCopies(env, 0);
  assert.equal(env.COPIES.all.size, 4);
  await refreshCopies(env, 3_600_000);
  assert.equal(env.COPIES.all.size, 4 + 5);
  const before = env.COPIES.all.get("nuvioone/colors.json");
  web = () => new Response('{"leagues":[],"events":[]}');
  await refreshCopies(env, 7_200_000);
  assert.equal(env.COPIES.all.get("nuvioone/colors.json"), before);
  assert.equal(worthKeeping(bytes("<html>an error page</html>")), false);
  const seen = new Set(Array.from({ length: 24 }, (_, h) => h).flatMap((h) => round(JSON.parse(good), h * 3_600_000)));
  assert.equal(seen.size, 4 + 98);
});

test("TheSportsDB works once it's switched on, for the app's own calls only", async () => {
  env = { ...env, TSDB_ON: "true", TSDB_KEY: "k" };
  web = (url) => new Response(url.includes("eventstv") ? '{"tvevents":[{"idEvent":"1","strEvent":"A vs B","strTimeStamp":"2026-12-26T15:00:00","strCountry":"Spain","strChannel":"DAZN"}]}' : '{"teams":[]}');
  assert.equal((await get("v1/tsdb/searchteams.php?t=Arsenal&x=1")).status, 200);
  assert.equal(asked[0], "https://www.thesportsdb.com/api/v1/json/k/searchteams.php?t=Arsenal");
  assert.equal((await get("v1/tsdb/eventsday.php")).status, 404);
  assert.deepEqual((await (await get("v1/sportsdb/tv.json")).json()).events, [{ n: "A vs B", t: "2026-12-26T15:00:00Z", c: { Spain: ["DAZN"] } }]);
});
