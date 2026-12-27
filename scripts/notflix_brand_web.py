#!/usr/bin/env python3
"""Puts the Notflix name and red on the launcher's phone web pages after an upstream merge.

Run from the repo root; running it again changes nothing.
"""
import os
import re

from notflix_brand_strings import brand

PAGES = [
    "app/src/main/java/com/nuvio/tv/core/launcher/LauncherSetupPage.kt",
    "app/src/main/assets/navidrome-setup.html",
    "music-tv/assets/navidrome-setup.html",
    "music-tv/assets/party/index.html",
    "music-tv/assets/phone-setup.html",
]
COLORS = {
    "#08070b": "#070707", "#14111c": "#141212", "#2a2436": "#2a2626", "#f8f6ff": "#f7f7f7",
    "#a9a4b8": "#a8a8a8", "#6d677e": "#6e6e6e", "#a78bfa": "#ff4d57", "#7c3aed": "#e50914",
    "#5eead4": "#ff4d57", "#22d3ee": "#e50914", "#0b0812": "#0b0909", "#0f0c16": "#0f0d0d",
    "#b8fff3": "#ffd1d4", "#1c1826": "#1c1919", "#101015": "#101010", "#d8ccff": "#ffd1d4",
    "#f2eefa": "#f5f5f1", "#2b1350": "#3d0a0f", "#150c25": "#160809", "#09080d": "#080707",
    "#3fd1e8": "#e50914", "#a99fc0": "#a8a8a8", "#c4bcd6": "#c8c8c8", "#7a3ff0": "#e50914",
    "#3a7cf7": "#b20710", "#9b7bff": "#e50914", "#b7a2ff": "#ff4d57", "#e6defa": "#eeeeee",
    "#d7d0e8": "#d6d6d6",
}
RGB = {"167,139,250": "229,9,20", "155,123,255": "229,9,20", "34,211,238": "229,9,20", "94,234,212": "255,77,87"}


def restyle(text):
    text = re.sub("|".join(COLORS), lambda m: COLORS[m.group(0).lower()], text, flags=re.I)
    for old, new in RGB.items():
        text = text.replace("rgba(" + old, "rgba(" + new)
    return brand(text)


def main():
    for path in PAGES:
        if not os.path.exists(path):
            continue
        with open(path, encoding="utf8") as f:
            old = f.read()
        new = restyle(old)
        if new != old:
            with open(path, "w", encoding="utf8") as f:
                f.write(new)
            print("branded", path)


if __name__ == "__main__":
    main()
