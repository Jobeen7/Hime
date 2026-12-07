#!/usr/bin/env python3
"""Fail-closed scan of the built resource.zip for third-party IME names.

The finished zip is a build product, not a repo file: the repo-wide grep
cannot see inside it, so the neutralized upstream lua/config must be
checked here, after every rebuild (see ci.yml / ci-fast-debug.yml /
release.yml "Scan resource.zip for third-party names").

The banned-name list is NOT spelled in this script: it is parsed at run
time from the single reject table
`RimeKnowledgeAssetsTest.BANNED_NAMES` (the same list the knowledge
assets test enforces; extending it is the one place names are spelled).
If the table cannot be parsed, the scan fails instead of passing silently.

Scope (G7-G6-P3-B): *.lua / *.yaml / *.yml / *.md / *.txt / *.json
inside the zip.
Exempt (already decided): dictionary data files -- anything under
shared/dicts/, shared/lua/data/ or shared/opencc/, and any *.dict.yaml
(their entries are ordinary words, not layout/distribution names).
Output lists only file:line + "命名命中", never the matched name.

Usage: python3 tools/scan-resource-names.py [resource.zip]
Exit 0 = clean, 1 = hit (or unreadable inputs).
"""

import re
import sys
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
REJECT_TABLE = (
    REPO_ROOT
    / "app/src/test/java/com/jobeen/hime/data/ai/assistant/rime/RimeKnowledgeAssetsTest.kt"
)
SCAN_SUFFIXES = (".lua", ".yaml", ".yml", ".md", ".txt", ".json")


def banned_names() -> list[str]:
    text = REJECT_TABLE.read_text(encoding="utf-8")
    match = re.search(r"BANNED_NAMES\s*=\s*listOf\((.*?)\)", text, re.DOTALL)
    if match is None:
        raise SystemExit(f"cannot parse BANNED_NAMES from {REJECT_TABLE}")
    names = re.findall(r'"([^"]+)"', match.group(1))
    if not names:
        raise SystemExit(f"BANNED_NAMES parsed empty from {REJECT_TABLE}")
    return [name.lower() for name in names]


def is_exempt(path: str) -> bool:
    return (
        path.startswith("shared/dicts/")
        or path.startswith("shared/lua/data/")
        or path.startswith("shared/opencc/")
        or path.endswith(".dict.yaml")
    )


def main(argv: list[str]) -> int:
    zip_path = Path(argv[1]) if len(argv) > 1 else (
        REPO_ROOT / "app/src/main/assets/resource.zip"
    )
    banned = banned_names()
    hits: list[str] = []
    with zipfile.ZipFile(zip_path) as zf:
        for info in zf.infolist():
            if info.is_dir():
                continue
            name = info.filename
            if is_exempt(name) or not name.lower().endswith(SCAN_SUFFIXES):
                continue
            text = zf.read(name).decode("utf-8", errors="replace")
            for lineno, line in enumerate(text.splitlines(), start=1):
                lowered = line.lower()
                if any(bad in lowered for bad in banned):
                    hits.append(f"{name}:{lineno}: 命名命中")
    for hit in sorted(set(hits)):
        print(hit)
    if hits:
        print(f"resource.zip 命名扫描：{len(set(hits))} 处命中", file=sys.stderr)
        return 1
    print("resource.zip 命名扫描：0 命中")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
