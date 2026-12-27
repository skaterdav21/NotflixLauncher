// TheSportsDB. Written but switched off: it needs its paid key (secret TSDB_KEY) and TSDB_ON set to "true" in wrangler.jsonc.
const API = "https://www.thesportsdb.com/api/v1/json/";
const WRESTLING = { wwe: 4444, aew: 4563, tna: 4455, boxing: 4445 };
/** The only calls the app makes, each with the parameters it uses. */
const CALLS = { "searchteams.php": ["t"], "search_all_leagues.php": ["s", "c"], "lookuptable.php": ["l", "s"] };

export const tsdbOn = (env) => env.TSDB_ON === "true" && !!env.TSDB_KEY;

async function ask(env, call) {
  const r = await fetch(`${API}${env.TSDB_KEY}/${call}`, { signal: AbortSignal.timeout(8000) });
  if (!r.ok) throw new Error("TheSportsDB answered " + r.status);
  return r.text();
}

/** Passes on one of [CALLS]; undefined for any other; null when it failed. */
export async function tsdbCall(name, search, env) {
  if (!Object.hasOwn(CALLS, name)) return undefined;
  const wanted = new URLSearchParams();
  for (const p of CALLS[name]) if (search.get(p)) wanted.set(p, search.get(p).slice(0, 80));
  return ask(env, `${name}?${wanted}`).catch(() => null);
}

const time = (e) => (e.strTimestamp ? e.strTimestamp.replace(" ", "T").replace(/(\+00:00|Z)?$/, "Z") : null);

/** The schedule file's shape, from each promotion's next events. */
export async function wrestling(env) {
  const leagues = Object.entries(WRESTLING);
  const lists = await Promise.all(leagues.map(async ([key, id]) => {
    const events = JSON.parse(await ask(env, "eventsnextleague.php?id=" + id)).events ?? [];
    return events.map((e) => ({
      id: String(e.idEvent), league: key, name: e.strEvent, start: time(e) ?? e.dateEvent, hasTime: !!time(e),
      venue: e.strVenue || null, city: e.strCity || null, country: e.strCountry || null,
    }));
  }));
  return { leagues: leagues.map(([key]) => ({ key })), events: lists.flat() };
}

/** Which channels show each game of the coming week, by country: {events: [{n, t, c: {country: [channel]}}]}. */
export async function tvListings(env, now) {
  const days = Array.from({ length: 7 }, (_, i) => new Date(now + i * 86_400_000).toISOString().slice(0, 10));
  const lists = await Promise.all(days.map((d) => ask(env, "eventstv.php?d=" + d).then((t) => JSON.parse(t).tvevents ?? [], () => [])));
  const games = new Map();
  for (const e of lists.flat()) {
    const start = e.strTimeStamp || e.strTimestamp || (e.dateEvent && e.strTime ? `${e.dateEvent}T${e.strTime}` : null);
    if (!start || !e.strEvent || !e.strCountry || !e.strChannel) continue;
    const game = games.get(e.idEvent) ?? { n: e.strEvent, t: start.replace(" ", "T").replace(/(\+00:00|Z)?$/, "Z"), c: {} };
    const channels = (game.c[e.strCountry] ??= []);
    if (!channels.includes(e.strChannel)) channels.push(e.strChannel);
    games.set(e.idEvent, game);
  }
  return { generatedAt: now, events: [...games.values()] };
}
