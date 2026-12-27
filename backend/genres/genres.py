#!/usr/bin/env python3
"""
On Demand's genre file: the TMDB genres of the best-known movies and shows, so the app can sort a provider's
whole catalogue without asking TMDB about each title. Run by .github/workflows/genre-file.yml.

  tmdb.tsv.gz   one title a line: kind (m or s), TMDB id, year, genre ids, title, original title when different
  index.json    {"v": 1, "made": seconds, "movies": count, "series": count}

This product uses the TMDB API but is not endorsed or certified by TMDB.
"""
import gzip
import json
import os
import sys
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

API = "https://api.themoviedb.org/3/"
KINDS = {"m": ("movie", "title", "release_date"), "s": ("tv", "name", "first_air_date")}
SORTS = ("popularity.desc", "vote_count.desc")
PAGES = int(os.environ.get("PAGES", "300"))
FEWEST = 20_000


def ask(path, **query):
    query["api_key"] = os.environ["TMDB_API_KEY"]
    url = f"{API}{path}?{urllib.parse.urlencode(query)}"
    for attempt in range(5):
        try:
            with urllib.request.urlopen(url, timeout=30) as answer:
                return json.load(answer)
        except (OSError, ValueError):  # never printed: the address holds the key
            time.sleep(2 ** attempt)
    return {}


def row(kind, item):
    _, name, date = KINDS[kind]
    tidy = lambda text: " ".join((text or "").split())
    title, original = tidy(item.get(name)), tidy(item.get("original_" + name))
    if not title or not item.get("genre_ids"):
        return None
    year = (item.get(date) or "")[:4]
    fields = [kind, str(item["id"]), year, ",".join(map(str, item["genre_ids"])), title]
    return "\t".join(fields + ([original] if original and original != title else []))


def main(folder):
    jobs = []
    for kind, (path, *_) in KINDS.items():
        for genre in ask(f"genre/{path}/list").get("genres", []):
            jobs += [(kind, genre["id"], sort, page) for sort in SORTS for page in range(1, PAGES + 1)]
    ended = {}

    def page(job):
        kind, genre, sort, number = job
        if number > ended.get(job[:3], PAGES):
            return kind, []
        found = ask(f"discover/{KINDS[kind][0]}", with_genres=genre, sort_by=sort, page=number, include_adult="false")
        ended[job[:3]] = found.get("total_pages", PAGES)
        return kind, found.get("results", [])

    titles = {"m": {}, "s": {}}
    with ThreadPoolExecutor(10) as pool:
        for kind, items in pool.map(page, jobs):
            for item in items:
                if line := row(kind, item):
                    titles[kind][item["id"]] = line
    counts = {kind: len(found) for kind, found in titles.items()}
    print("movies", counts["m"], "series", counts["s"])
    if sum(counts.values()) < FEWEST:
        sys.exit("Too few titles: the file already there is kept.")
    folder.mkdir(parents=True, exist_ok=True)
    with gzip.open(folder / "tmdb.tsv.gz", "wt", encoding="utf-8", newline="\n") as out:
        out.writelines(line + "\n" for found in titles.values() for line in found.values())
    index = {"v": 1, "made": int(time.time()), "movies": counts["m"], "series": counts["s"]}
    (folder / "index.json").write_text(json.dumps(index) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
