#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Generate the Hime emoji-search keyword index from CLDR data.

Reads EmojiData.kt (the only authority for which emoji exist in Hime),
takes the intersection with Unicode CLDR zh/en annotations + zh/en
territory names, and writes app/src/main/assets/emoji-search.json
(a flat emoji -> keywords map, Chinese terms first, then English).

Sources (fetched at generation time, see emoji-search-SOURCE.txt):
- https://raw.githubusercontent.com/unicode-org/cldr/04675a30359efd9b9f734674d62cf36b01f7bac8/common/annotations/zh.xml
- https://raw.githubusercontent.com/unicode-org/cldr/04675a30359efd9b9f734674d62cf36b01f7bac8/common/annotations/en.xml
- https://raw.githubusercontent.com/unicode-org/cldr-json/7d2b9cb11cec08f4d333ad73209deb3df0711c3b/cldr-json/cldr-localenames-full/main/zh/territories.json
- https://raw.githubusercontent.com/unicode-org/cldr-json/7d2b9cb11cec08f4d333ad73209deb3df0711c3b/cldr-json/cldr-localenames-full/main/en/territories.json

Fallback chain per symbol (first hit wins, group name always appended):
1. exact CLDR annotation for the symbol;
2. same symbol without VS16 (U+FE0F);
3. first ZWJ component that has an annotation;
4. regional-indicator pair -> ISO code + territory names;
5. subdivision flag tag sequence -> England/Scotland/Wales names;
6. group name only (guarantees every entry is non-empty).

Usage:
    python3 tools/gen-emoji-search-index.py [--check]
With --check, only verifies the on-disk index covers EmojiTable
(double zero-difference) without rewriting it.
"""
import json
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
EMOJI_DATA = ROOT / "app/src/main/java/com/jobeen/hime/data/EmojiData.kt"
ASSETS = ROOT / "app/src/main/assets"
INDEX_PATH = ASSETS / "emoji-search.json"

GROUP_NAMES = {
    "😀": "表情符号",
    "👋": "人员",
    "🌸": "动物与自然",
    "🎂": "餐饮",
    "🚘": "旅行与地点",
    "⚽": "活动与事件",
    "💡": "物体",
    "#️⃣": "符号",
    "🏁": "旗子",
}

SUBDIVISION_FLAGS = {
    "gbeng": ("英格兰", "England"),
    "gbsct": ("苏格兰", "Scotland"),
    "gbwls": ("威尔士", "Wales"),
}

# CLDR 无注释的键帽符号：最小手工别名补充（与来源仓做法同口径）。
HAND_ALIASES = {
    "#️⃣": ["井号", "井"],
    "*️⃣": ["星号", "星"],
    "🔟": ["十", "10"],
}

URLS = {
    "zh_ann": "https://raw.githubusercontent.com/unicode-org/cldr/04675a30359efd9b9f734674d62cf36b01f7bac8/common/annotations/zh.xml",
    "en_ann": "https://raw.githubusercontent.com/unicode-org/cldr/04675a30359efd9b9f734674d62cf36b01f7bac8/common/annotations/en.xml",
    "zh_terr": "https://raw.githubusercontent.com/unicode-org/cldr-json/7d2b9cb11cec08f4d333ad73209deb3df0711c3b/cldr-json/cldr-localenames-full/main/zh/territories.json",
    "en_terr": "https://raw.githubusercontent.com/unicode-org/cldr-json/7d2b9cb11cec08f4d333ad73209deb3df0711c3b/cldr-json/cldr-localenames-full/main/en/territories.json",
}

VS16 = "\ufe0f"
ZWJ = "\u200d"


def parse_emoji_table():
    """Return [(group_label, [symbols...]), ...] in EmojiData.kt order."""
    text = EMOJI_DATA.read_text(encoding="utf-8")
    groups = []
    label_pat = re.compile(r'Symbol\.Category\("([^"]*)"\) to arrayOf\(')
    str_pat = re.compile(r'"((?:[^"\\]|\\.)*)"')
    pos = 0
    while True:
        m = label_pat.search(text, pos)
        if not m:
            break
        label = m.group(1)
        start = m.end()
        # arrayOf(...) ends at the closing paren at indent 4.
        end = text.find("\n    )", start)
        if end < 0:
            end = len(text)
        block = text[start:end]
        # The file is UTF-8 with literal emoji, so group(1) is already correct.
        symbols = [sm.group(1) for sm in str_pat.finditer(block)]
        groups.append((label, symbols))
        pos = end
    return groups


MAX_FETCH_BYTES = 32 * 1024 * 1024


def fetch(url):
    req = urllib.request.Request(url, headers={"User-Agent": "hime-index-gen/1.0"})
    with urllib.request.urlopen(req, timeout=60) as r:
        data = r.read(MAX_FETCH_BYTES + 1)
    if len(data) > MAX_FETCH_BYTES:
        raise ValueError(f"fetch exceeds {MAX_FETCH_BYTES} bytes: {url}")
    return data


def parse_annotations(xml_bytes):
    """Return {emoji: (tts_or_None, [keywords...])}."""
    root = ET.fromstring(xml_bytes)
    out = {}
    for ann in root.iter("annotation"):
        cp = ann.get("cp")
        if cp is None:
            continue
        text = (ann.text or "").strip()
        if not text:
            continue
        words = [w.strip() for w in text.split("|") if w.strip()]
        if ann.get("type") == "tts":
            old = out.get(cp, (None, []))
            out[cp] = (words[0] if words else None, old[1])
        else:
            old = out.get(cp, (None, []))
            out[cp] = (old[0], old[1] + words)
    return out


def parse_territories(json_bytes):
    data = json.loads(json_bytes)
    main = data["main"]
    locale = next(iter(main))
    return main[locale]["localeDisplayNames"]["territories"]


def dedup(seq):
    seen = set()
    out = []
    for x in seq:
        if x not in seen:
            seen.add(x)
            out.append(x)
    return out


def regional_indicators(symbol):
    """Return the ISO code if symbol is exactly two regional indicators."""
    cps = [ord(c) for c in symbol]
    if len(cps) == 2 and all(0x1F1E6 <= c <= 0x1F1FF for c in cps):
        return "".join(chr(c - 0x1F1E6 + ord("A")) for c in cps)
    return None


def subdivision_code(symbol):
    """Return the tag-letter code for a subdivision flag, else None."""
    cps = [ord(c) for c in symbol]
    if not cps or cps[0] != 0x1F3F4:
        return None
    tags = [c for c in cps if 0xE0020 <= c <= 0xE007E]
    if not tags or cps[-1] != 0xE007F:
        return None
    # Tag 字符 U+E0020..U+E007E 与 ASCII 0x20..0x7E 一一对应
    #（分区旗的 tag 字母是大写，如 GBENG，统一转小写）。
    return "".join(chr(c - 0xE0020) for c in tags).lower()


def keywords_for(symbol, group_name, zh_ann, en_ann, zh_terr, en_terr):
    words = []

    def add_ann(ann):
        if ann is None:
            return False
        tts, kws = ann
        if tts:
            words.append(tts)
        words.extend(kws)
        return True

    # Flags first: territory names beat any annotation.
    code = regional_indicators(symbol)
    if code is not None:
        words.append(code)
        if code in zh_terr:
            words.append(zh_terr[code])
        if code in en_terr:
            words.append(en_terr[code])
    else:
        sub = subdivision_code(symbol)
        if sub is not None and sub in SUBDIVISION_FLAGS:
            words.extend(SUBDIVISION_FLAGS[sub])
        # Exact annotation, then VS16-stripped, then ZWJ components.
        if symbol not in zh_ann and symbol not in en_ann:
            stripped = symbol.replace(VS16, "")
            found = False
            if stripped != symbol:
                found = add_ann(zh_ann.get(stripped)) | add_ann(en_ann.get(stripped))
            if not found:
                for part in symbol.split(ZWJ):
                    if not part:
                        continue
                    hit = add_ann(zh_ann.get(part)) | add_ann(en_ann.get(part))
                    if hit:
                        break
                    hit2 = add_ann(zh_ann.get(part.replace(VS16, ""))) | add_ann(
                        en_ann.get(part.replace(VS16, ""))
                    )
                    if hit2:
                        break
        else:
            add_ann(zh_ann.get(symbol))
            add_ann(en_ann.get(symbol))
    # Chinese terms first, then English (stable dedup keeps that order:
    # zh annotations were added before en ones above).
    words = dedup(words)
    words.extend(w for w in HAND_ALIASES.get(symbol, []) if w not in words)
    # Group name last: guarantees a non-empty list and group search.
    if group_name not in words:
        words.append(group_name)
    return words


def build():
    groups = parse_emoji_table()
    zh_ann = parse_annotations(fetch(URLS["zh_ann"]))
    en_ann = parse_annotations(fetch(URLS["en_ann"]))
    zh_terr = parse_territories(fetch(URLS["zh_terr"]))
    en_terr = parse_territories(fetch(URLS["en_terr"]))
    index = {}
    for label, symbols in groups:
        group_name = GROUP_NAMES.get(label, label)
        for symbol in symbols:
            if symbol in index:
                continue
            index[symbol] = keywords_for(
                symbol, group_name, zh_ann, en_ann, zh_terr, en_terr
            )
    return index, groups


def main():
    check_only = "--check" in sys.argv
    groups = parse_emoji_table()
    table_symbols = dedup(s for _, syms in groups for s in syms)
    if check_only:
        index = json.loads(INDEX_PATH.read_text(encoding="utf-8"))
        missing = [s for s in table_symbols if s not in index]
        extra = [s for s in index if s not in set(table_symbols)]
        empty = [s for s, w in index.items() if not w]
        dupes = [s for s, w in index.items() if len(w) != len(set(w))]
        print(f"table distinct: {len(table_symbols)}; index entries: {len(index)}")
        print(f"missing: {len(missing)}; extra: {len(extra)}; empty: {len(empty)}; dupes: {len(dupes)}")
        if missing[:5]:
            print("missing sample:", missing[:5])
        if extra[:5]:
            print("extra sample:", extra[:5])
        return 0 if not (missing or extra or empty or dupes) else 1
    index, _ = build()
    INDEX_PATH.write_text(
        json.dumps(index, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )
    total_words = sum(len(w) for w in index.values())
    group_only = sum(
        1 for label, syms in groups for s in set(syms)
        if index[s] == [GROUP_NAMES.get(label, label)]
    )
    print(f"groups: {len(groups)}; table distinct: {len(table_symbols)}")
    print(f"index entries: {len(index)}; total keywords: {total_words}")
    print(f"avg keywords/entry: {total_words / max(len(index), 1):.2f}")
    print(f"group-name-only entries (fallback): {group_only}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
