"""Writes src/leagues.json (file name -> ESPN path) from the app's own league list. Run it when leagues are added there."""
import json
import re
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
CATALOG = HERE / "../../app/src/main/java/com/nuvio/tv/livetv/sports/SportsCatalog.kt"
OTHERS = ("cricket/", "hockeytech/", "milb/")  # not read from ESPN's scoreboards
TEXT = r'"(?:[^"\\]|\\.)*"'


def arguments(text, start):
    """What's between the bracket before [start] and its closing one."""
    depth, i, quoted = 1, start, False
    while depth:
        c = text[i]
        if c == '"' and text[i - 1] != "\\":
            quoted = not quoted
        elif not quoted:
            depth += (c == "(") - (c == ")")
        i += 1
    return text[start:i - 1]


def leagues(text):
    out = {}
    for m in re.finditer(r"(?<![\w.])(League|soc|rug)\((?=\")", text):
        args = arguments(text, m.end())
        first = re.match(r'"([^"]+)"', args).group(1)
        if "$" in first:
            continue
        if m.group(1) == "League":
            path = re.match(rf'{TEXT},\s*Sport\.\w+,\s*{TEXT},\s*{TEXT},\s*"([^"]+)"', args)
            if not path or path.group(1).startswith(OTHERS):
                continue
            name, path = first, path.group(1)
        else:
            name = path = {"soc": "soccer/", "rug": "rugby/"}[m.group(1)] + first
        query = re.search(r'espnQuery = "([^"]*)"', args)
        out[re.sub(r"[^a-zA-Z0-9]+", "_", name)] = path + ("|" + query.group(1) if query else "")
    return out


if __name__ == "__main__":
    found = leagues(CATALOG.read_text(encoding="utf-8"))
    (HERE / "src/leagues.json").write_text(json.dumps(found, indent=1, sort_keys=True) + "\n", encoding="utf-8", newline="\n")
    print(len(found), "leagues")
