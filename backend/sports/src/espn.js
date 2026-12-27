// ESPN's scoreboards for yesterday, today and tomorrow, in the shape of the shared files the app reads.
import leagues from "./leagues.json" with { type: "json" };

const ESPN = "https://site.api.espn.com/apis/site/v2/sports/";
const DAY = 86_400_000;

/** ESPN's days are US Eastern: "20261225". */
export const easternDay = (ms) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: "America/New_York", year: "numeric", month: "2-digit", day: "2-digit" })
    .format(ms).replaceAll("-", "");

/** The file for [id] as text; undefined for a league we don't have; null when ESPN gave nothing. */
export async function scoreboards(id, now) {
  const league = Object.hasOwn(leagues, id) ? leagues[id] : undefined;
  if (!league) return undefined;
  const [path, query = ""] = league.split("|");
  const days = await Promise.all([now - DAY, now, now + DAY].map(async (ms) => {
    const day = easternDay(ms);
    try {
      const r = await fetch(`${ESPN}${path}/scoreboard?dates=${day}&limit=1000${query}`, {
        headers: { accept: "application/json" }, signal: AbortSignal.timeout(8000),
      });
      const raw = r.ok ? await r.text() : "";
      // Passed on as text, never read: these are large, and the free plan allows little work per request.
      return raw.startsWith("{") ? `"${day}":{"fetchedAt":${now},"raw":${JSON.stringify(raw)}}` : null;
    } catch {
      return null;
    }
  }));
  const got = days.filter(Boolean);
  return got.length ? `{"source":"ESPN","id":${JSON.stringify(path)},"days":{${got.join(",")}}}` : null;
}
