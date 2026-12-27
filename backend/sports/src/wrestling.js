// One wrestling and boxing schedule out of several: for each promotion, the source that knows most of what's still to come.
const RECENT = 86_400_000;

export function mergeWrestling(files, now) {
  const best = new Map();
  for (const file of files) {
    const events = Map.groupBy((file?.events ?? []).filter((e) => e?.league && e.name && e.start), (e) => e.league);
    for (const [league, list] of events) {
      const coming = list.filter((e) => Date.parse(e.start) > now - RECENT).length;
      if (coming > (best.get(league)?.coming ?? 0)) {
        best.set(league, { coming, list, info: (file.leagues ?? []).find((l) => l.key === league) });
      }
    }
  }
  if (!best.size) return null;
  const all = [...best.values()];
  return {
    source: "Nuvio One and NuvioPlusIPTV public files",
    generatedAt: now,
    leagues: all.map((b) => b.info).filter(Boolean),
    events: all.flatMap((b) => b.list).sort((a, b) => (a.start < b.start ? -1 : 1)),
  };
}
