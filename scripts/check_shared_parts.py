#!/usr/bin/env python3
"""Stops new home-made parts (docs/THEME.md, "Shared parts"): pages use the shared ones, which follow the theme.

Nine things are counted in each Kotlin file of the app and of Music:
  highlights  a highlight drawn by hand (skinControlRing, skinFocusFill, focusRing.border/brush) instead of nuvioRowLook,
              nuvioTileLook, nuvioFieldLook or a shared part that has one;
  buttons     a TV button, card or surface used as it comes (Button(...), Card(...), Surface(...)) instead of
              NuvioActionButton, NuvioRoundButton, NuvioTab, NuvioTile or NuvioMenuRow;
  corners     a corner typed in (RoundedCornerShape(12.dp)) instead of the theme's (NuvioTheme.radii, shapes, pageCorner);
  fonts       a font picked in a page (fontFamily = ...) instead of MaterialTheme.typography's;
  dates       a day and a month typed in one region's order ("EEE d MMM") instead of datePattern("EEEdMMM");
  sizes       a shared tab or button given a height or size by the page (NuvioTab(..., Modifier.height(40.dp))): they
              have the theme's own;
  tiles       a tile or card (NuvioTile, nuvioTileLook, MuiFocusBox(card = true)) with a width or height typed in: a card's size
              comes from the poster size setting (docs/THEME.md, section 8);
  keysonly    something the remote can stand on (.focusable()) with no tap for a finger near it: it needs mobileTap,
              clickable or an accessibility click (a plain TV button is fine, the phone presses it: MobileTouch);
  textboxes   a text box (BasicTextField, OutlinedTextField, TextField) without textBoxKeys(): some remotes get stuck in it.

Today's counts are the baseline (scripts/shared_parts_baseline.txt) and may only go down: the check fails when a file has
more of any than its baseline, or a new file has any. After moving a page over, run --update to lower it.

  scripts/check_shared_parts.py            check (CI)
  scripts/check_shared_parts.py --update   rewrite the baseline from the files as they are

On purpose: "theme-check: ok: <why>" on the line, or "theme-check: off" in the file's first 40 lines. The shared parts
themselves (OWN) are not counted.
"""
import re
import sys

from check_hardcoded import FILE_OFF, LINE_OK, ROOT, grown, read_counts, sources, write_counts
from check_clipping import without_comments

BASELINE = ROOT / "scripts/shared_parts_baseline.txt"
OWN = re.compile(r"ui/theme/|ui/components/(?:Nuvio\w+|SkinSurfaces|SkinFrost|PageCards|LightweightCard|LoadingIndicator)\.kt$")
PATTERNS = {
    "highlights": re.compile(r"\b(?:skinControlRing|skinFocusFill)\s*\(|\bfocusRing\s*\.\s*(?:border|brush)\s*\("),
    "buttons": re.compile(r"(?<![\w.])(?:Button|OutlinedButton|WideButton|IconButton|OutlinedIconButton|Card|ClassicCard|CompactCard|Surface)\s*\((?!\s*\))"),
    "corners": re.compile(r"\bRoundedCornerShape\s*\([^()]*?\b\d+(?:\.\d+)?f?\.dp"),
    "fonts": re.compile(r"\bfontFamily\s*=(?!=)"),
}
KINDS = (*PATTERNS, "dates", "sizes", "tiles", "keysonly", "textboxes")

# In the text itself: the code has its strings blanked out. A line that is a comment doesn't count.
DATE = re.compile(r"(?m)^(?!\s*(?://|/?\*)).*?\"[^\"\n]*\b(?:d MMMM?|MMMM? d)\b[^\"\n]*\"")

PART = re.compile(r"(?<![\w.])(?:NuvioTab|NuvioSubTab|NuvioActionButton|NuvioRoundButton|NuvioButtonSurface|MuiTab|MuiSubTab|MuiTopRound|MuiPill|MuiRoundButton)\s*\(")
SIZED = re.compile(r"\.\s*(?:height|size|requiredHeight|requiredSize)\s*\(\s*(?:width\s*=\s*[^,()]+,\s*)?(?:height\s*=\s*)?\d")
TILE = re.compile(r"(?<![\w.])(?:NuvioTile|MuiFocusBox)\s*\(")
TILE_LOOK = re.compile(r"\.\s*nuvioTileLook\s*\(")
CARD = re.compile(r"\bcard\s*=\s*true")
TYPED_SIZE = re.compile(r"\.\s*(?:requiredW|w|requiredH|h|requiredS|s)(?:idth|eight|ize)\s*\((?:[^()]|\([^()]*\))*?\d\s*\.dp")
FOCUSABLE = re.compile(r"\.\s*focusable\s*\(")
TOUCH = re.compile(r"\b(?:mobile(?:\w*Tap\w*|Scrub|ReorderDrag)|spokenTap|spokenSlider|verticalScroll|pointerInput|clickable|combinedClickable|accessibilityClick|onClick)\b")
TEXT_BOX = re.compile(r"(?<![\w])(?:Basic|Outlined)?TextField\s*\(")
NEAR = 30  # lines either way: one part's modifiers and its content


def arguments(code, start):
    """The text between the bracket that opens at [start] - 1 and the one that closes it."""
    depth = 1
    for i in range(start, len(code)):
        depth += {"(": 1, ")": -1}.get(code[i], 0)
        if depth == 0:
            return code[start:i]
    return code[start:]


def sized_parts(code):
    """Where a shared tab or button is called with a size of the page's own."""
    return [m.start() for m in PART.finditer(code) if SIZED.search(arguments(code, m.end()))]


def call_around(code, at):
    """What stands in the brackets round [at], or nothing when a brace is nearer."""
    depth = 0
    for i in range(at - 1, -1, -1):
        if code[i] == ")":
            depth += 1
        elif code[i] == "(":
            if depth == 0:
                return arguments(code, i + 1)
            depth -= 1
        elif code[i] in "{}" and depth == 0:
            return ""
    return ""


def sized_tiles(code):
    """Where a tile or card is given a width or height of the page's own."""
    calls = ((m, arguments(code, m.end())) for m in TILE.finditer(code))
    tiles = [m.start() for m, a in calls if TYPED_SIZE.search(a) and (m[0].startswith("Nuvio") or CARD.search(a))]
    return tiles + [m.start() for m in TILE_LOOK.finditer(code) if TYPED_SIZE.search(call_around(code, m.start()))]


def keys_only(code):
    """Where something takes the remote's highlight and nothing near it takes a finger."""
    lines = code.splitlines()
    at = [m.start() for m in FOCUSABLE.finditer(code)]
    rows = [(a, code.count("\n", 0, a)) for a in at]
    return [a for a, row in rows if not TOUCH.search("\n".join(lines[max(0, row - NEAR):row + NEAR + 1]))]


def stuck_text_boxes(code):
    """Where a text box is made without textBoxKeys: a remote that calls itself a keyboard can't leave it."""
    return [m.start() for m in TEXT_BOX.finditer(code) if "textBoxKeys()" not in arguments(code, m.end())]


def counts(text):
    """{kind: n} for one file's text."""
    lines = text.splitlines()
    if any(FILE_OFF in l for l in lines[:40]):
        return dict.fromkeys(KINDS, 0)
    code = without_comments(text)
    n = {}
    found = {kind: [m.start() for m in pattern.finditer(code)] for kind, pattern in PATTERNS.items()}
    found["dates"] = [m.end() for m in DATE.finditer(text)]
    found["sizes"], found["tiles"] = sized_parts(code), sized_tiles(code)
    found["keysonly"], found["textboxes"] = keys_only(code), stuck_text_boxes(code)
    for kind in KINDS:
        at = (lines[code.count("\n", 0, i)] for i in found[kind])
        n[kind] = sum(1 for l in at if LINE_OK not in l and not l.startswith("import "))
    return n


def current():
    return {f: counts((ROOT / f).read_text(encoding="utf-8", errors="replace")) for f in sources() if not OWN.search(f)}


if __name__ == "__main__":
    now = current()
    if "--update" in sys.argv:
        write_counts(BASELINE, KINDS, now, "Highlights, buttons, corners, fonts and sizes set by hand, and parts only a remote can use,", "check_shared_parts.py")
        sys.exit(0)
    found = grown(now, read_counts(BASELINE, KINDS), KINDS)
    if found:
        print("New home-made parts in these files (docs/THEME.md, \"Shared parts\"):")
        print("\n".join(found))
        print("Use nuvioRowLook / nuvioTileLook for a highlight; NuvioActionButton, NuvioRoundButton, NuvioTab, NuvioTile or "
              "NuvioMenuRow for\na button; NuvioTheme.radii, NuvioTheme.shapes or pageCorner() for a corner; MaterialTheme.typography for a font; datePattern() for a date;\n"
              "no height or size on a shared tab or button; a card's size from PageCards, PosterCardStyle or rememberHomeWideCardSize; mobileTap or clickable on anything the remote can stand on; textBoxKeys() last on a text box.\n"
              "Meant on purpose: mark the line \"// theme-check: ok: <why>\". After moving a page over: --update.")
        sys.exit(1)
    print("No new home-made highlights, buttons, corners, fonts, dates, sizes or tile sizes, and nothing new a finger can't use.")
