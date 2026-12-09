#!/usr/bin/env python3
"""Generate the workspace icon catalog shipped with Scrollix.

Material Symbols are Apache-2.0. The script fetches the public Google Fonts
metadata and the rounded outlined SVG of every symbol, keeps each single path
and writes a compressed JSON asset consumed by the workspace icon picker.

Run manually when the catalog should be refreshed:

    python3 scripts/generate-workspace-icons.py

No build step calls this script and the app never fetches icons at runtime.
"""

from __future__ import annotations

import concurrent.futures
import gzip
import json
import re
import sys
import urllib.request
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CACHE_DIR = ROOT / ".cache" / "workspace-icons"
OUTPUT = ROOT / "shared" / "composeResources" / "files" / "workspace_icons.json.gz"

METADATA_URL = "https://fonts.google.com/metadata/icons?key=material_symbols&incomplete=true"
SVG_URL = (
    "https://fonts.gstatic.com/s/i/short-term/release/"
    "materialsymbolsrounded/{name}/default/24px.svg"
)
PATH_RE = re.compile(r'<path[^>]*\bd="([^"]+)"')
USER_AGENT = "Scrollix workspace icon generator (+https://github.com/mrboomdev/scrollix)"


def fetch(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def load_metadata() -> dict:
    cache = CACHE_DIR / "metadata.json"
    CACHE_DIR.mkdir(parents=True, exist_ok=True)

    if cache.exists() and cache.stat().st_size > 0:
        raw = cache.read_bytes()
    else:
        print("Downloading Material Symbols metadata…")
        raw = fetch(METADATA_URL)
        cache.write_bytes(raw)

    # Google prefixes the JSON with an anti-hijack marker.
    text = raw.decode("utf-8")
    if text.startswith(")]}'"):
        text = text.split("\n", 1)[1]

    return json.loads(text)


def symbol_path(icon: dict) -> tuple[str, str] | None:
    name = icon.get("name")
    if not name:
        return None

    cache = CACHE_DIR / "svg" / f"{name}.svg"
    cache.parent.mkdir(parents=True, exist_ok=True)

    if cache.exists() and cache.stat().st_size > 0:
        svg = cache.read_text("utf-8")
    else:
        try:
            svg = fetch(SVG_URL.format(name=name)).decode("utf-8")
        except Exception as error:  # noqa: BLE001 - report the exact symbol
            print(f"  ! {name}: {error}", file=sys.stderr)
            return None

        cache.write_text(svg, "utf-8")

    match = PATH_RE.search(svg)
    if match is None:
        print(f"  ! {name}: no <path d=…> in the SVG", file=sys.stderr)
        return None

    return name, match.group(1)


def main() -> int:
    metadata = load_metadata()

    icons = [
        icon
        for icon in metadata.get("icons", [])
        if "Material Symbols Rounded" not in icon.get("unsupported_families", [])
    ]

    # The metadata repeats some names across legacy families; one entry per
    # symbol name is enough for the picker.
    unique = {icon["name"]: icon for icon in icons if icon.get("name")}
    print(f"Preparing {len(unique)} rounded outlined symbols…")

    results: dict[str, tuple[dict, str]] = {}
    failures: list[str] = []

    with concurrent.futures.ThreadPoolExecutor(max_workers=32) as pool:
        futures = {
            pool.submit(symbol_path, icon): icon
            for icon in sorted(unique.values(), key=lambda item: item["name"])
        }

        for index, future in enumerate(concurrent.futures.as_completed(futures), start=1):
            icon = futures[future]
            result = future.result()

            if result is None:
                failures.append(icon["name"])
            else:
                name, path = result
                results[name] = (icon, path)

            if index % 250 == 0 or index == len(futures):
                print(f"  {index}/{len(futures)}")

    if failures:
        print(
            f"Refusing to write a partial catalog: {len(failures)} symbols failed "
            f"({', '.join(sorted(failures)[:10])}…).",
            file=sys.stderr,
        )
        return 1

    payload_icons = []
    for name in sorted(results):
        icon, path = results[name]
        payload_icons.append(
            {
                "name": name,
                "path": path,
                "tags": icon.get("tags") or [],
                "categories": icon.get("categories") or [],
                "popularity": icon.get("popularity") or 0,
            }
        )

    payload = {
        "version": 1,
        "snapshot": date.today().isoformat(),
        "icons": payload_icons,
    }

    text = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_bytes(gzip.compress(text, compresslevel=9, mtime=0))

    print(
        f"Wrote {OUTPUT.relative_to(ROOT)}: "
        f"{len(payload_icons)} icons, {len(text):,} bytes raw, "
        f"{OUTPUT.stat().st_size:,} bytes gzipped."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
