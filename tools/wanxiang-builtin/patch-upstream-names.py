#!/usr/bin/env python3
"""Neutralize one upstream shuangpin layout name at packaging time.

The upstream lite package names one shuangpin layout after a third-party
input method. Hime ships that layout under a generic name instead. The
rename touches only the files the switch path reads or shows:

  - shared/wanxiang_algebra.yaml: the layout's sections (one per profile)
    plus the two comments that name it;
  - shared/lua/wanxiang/set_schema.lua: the switch-code map (the new code
    is added, the old code stays as a compatibility alias pointing at the
    generic name) plus a legacy-name rewrite, so user configs that still
    carry the old layout name are healed to the switch target the next
    time any switch code runs;
  - shared/lua/wanxiang/wanxiang.lua: the input-type marker value and its
    comment;
  - shared/lua/wanxiang/input_statistics.lua: the statistics label and
    its map key;
  - shared/custom/wanxiang_*.custom.yaml: the option-list comments.

The old name and the old code are never spelled in this script: both are
derived at run time from the already-renamed overlay source
(tools/wanxiang-builtin/wanxiang_english.schema.yaml) by diffing its
option list against the upstream template's list -- the first differing
entry is the old name, and the switch-code map entry carrying that name
gives the old code. Every replacement is counted and asserted; any
unexpected upstream text fails the build instead of silently shipping a
half-renamed package. Dictionary data files are never touched (their
entries are ordinary words, not layout names).

Usage (from build-resource.sh, always on a freshly extracted tree):
  python3 patch-upstream-names.py <shared-dir> <overlay-dir>
"""

import re
import sys
from pathlib import Path

NEW_NAME = "通用双拼"
NEW_CODE = "/tysp"
NEW_STEM = "tysp"

ALGEBRA = "wanxiang_algebra.yaml"
SET_SCHEMA = "lua/wanxiang/set_schema.lua"
WANXIANG_LUA = "lua/wanxiang/wanxiang.lua"
STATS_LUA = "lua/wanxiang/input_statistics.lua"
CUSTOM_TEMPLATES = [
    "custom/wanxiang_english.custom.yaml",
    "custom/wanxiang_lite.custom.yaml",
    "custom/wanxiang_mixedcode.custom.yaml",
    "custom/wanxiang_reverse.custom.yaml",
]


def _option_list(path: Path, anchor: str) -> list[str]:
    for line in path.read_text(encoding="utf-8").splitlines():
        if anchor in line and "（" in line and "）" in line:
            inner = line.split("（", 1)[1].split("）", 1)[0]
            return [item.strip() for item in inner.split(",") if item.strip()]
    raise SystemExit(f"option list not found in {path}")


def _derive_legacy_names(shared: Path, overlay: Path) -> tuple[str, str]:
    """Return (old layout name, old switch code) derived from the overlay."""
    anchor = "wanxiang_algebra:/english/全拼"
    new_list = _option_list(overlay / "wanxiang_english.schema.yaml", anchor)
    old_list = _option_list(shared / "custom/wanxiang_english.custom.yaml", anchor)
    legacy = None
    for index, (old_item, new_item) in enumerate(zip(old_list, new_list)):
        if old_item != new_item:
            legacy = old_item
            if new_item != NEW_NAME:
                raise SystemExit(
                    f"first differing option is not the generic name: {new_item!r}"
                )
            # The rest of the overlay list must continue to match the
            # template (the template may list further layouts the overlay
            # does not offer).
            if new_list[index + 1:] != old_list[index + 1:index + 1 + len(new_list[index + 1:])]:
                raise SystemExit("option lists diverge past the renamed entry")
            break
    if legacy is None:
        raise SystemExit("overlay and template option lists are identical")
    schema_lua = (shared / SET_SCHEMA).read_text(encoding="utf-8")
    key = None
    for match in re.finditer(r'\["(/[^"]+)"\]\s*=\s*"([^"]+)"', schema_lua):
        if match.group(2) == legacy:
            if key is not None:
                raise SystemExit("legacy layout name maps from two switch codes")
            key = match.group(1)
    if key is None:
        raise SystemExit("no switch-code map entry carries the legacy layout name")
    return legacy, key


def _replace(path: Path, old: str, new: str, expect: int | None) -> int:
    text = path.read_text(encoding="utf-8")
    count = text.count(old)
    if expect is not None and count != expect:
        raise SystemExit(f"{path}: expected {expect} occurrence(s) of {old!r}, found {count}")
    if count == 0:
        raise SystemExit(f"{path}: no occurrence of {old!r}")
    path.write_text(text.replace(old, new), encoding="utf-8")
    return count


def _replace_regex(path: Path, pattern: str, new: str, expect: int) -> int:
    text = path.read_text(encoding="utf-8")
    found, count = re.subn(pattern, new, text)
    if count != expect:
        raise SystemExit(f"{path}: expected {expect} match(es) of {pattern!r}, found {count}")
    path.write_text(found, encoding="utf-8")
    return count


def main(argv: list[str]) -> int:
    shared = Path(argv[1])
    overlay = Path(argv[2])
    legacy, legacy_code = _derive_legacy_names(shared, overlay)
    legacy_stem = legacy_code[1:]
    if not legacy_code.startswith("/") or not legacy_stem:
        raise SystemExit(f"unexpected legacy switch code: {legacy_code!r}")
    print(f"renaming legacy layout to {NEW_NAME!r} (new code {NEW_CODE}, old code kept as alias)")

    # 1. Algebra: every section header and comment naming the layout.
    _replace(shared / ALGEBRA, legacy, NEW_NAME, expect=None)

    # 2. Upstream custom templates: option-list comments only.
    for rel in CUSTOM_TEMPLATES:
        _replace(shared / rel, legacy, NEW_NAME, expect=1)

    # 3. Switch-code map: old code stays as a compatibility alias, new
    #    code is added next to it; both point at the generic name.
    schema_path = shared / SET_SCHEMA
    _replace(schema_path, f'"{legacy}"', f'"{NEW_NAME}"', expect=1)
    text = schema_path.read_text(encoding="utf-8")
    key = '["' + NEW_CODE + '"]'
    compat_line = f'        {key:<12} = "{NEW_NAME}",'
    anchor = f' = "{NEW_NAME}",'
    lines = text.splitlines(keepends=True)
    hit = [i for i, line in enumerate(lines) if anchor in line]
    if len(hit) != 1:
        raise SystemExit(f"{schema_path}: expected 1 compat map line, found {len(hit)}")
    lines.insert(hit[0] + 1, compat_line + "\n")
    schema_path.write_text("".join(lines), encoding="utf-8")

    # 4. Legacy-name migration: user configs that still carry the old
    #    layout name are rewritten to the switch target on the next
    #    switch (see replace_schema). The old name appears here only as
    #    a migration key inside the built package, never in the repo.
    text = schema_path.read_text(encoding="utf-8")
    table_anchor = "local tone_required_schema = {"
    if text.count(table_anchor) != 1:
        raise SystemExit(f"{schema_path}: tone_required_schema anchor not unique")
    table = (
        "-- 曾用布局名迁移：用户配置里若还写着旧布局名，下次切换任意方案时\n"
        "-- 一并改写为切换目标（见 replace_schema）。键为旧名，值仅作集合标记。\n"
        "local legacy_schema_names = {\n"
        f'    ["{legacy}"] = true,\n'
        "}\n\n"
    )
    text = text.replace(table_anchor, table + table_anchor, 1)
    branch_anchor = "            return prefix .. name\n"
    if text.count(branch_anchor) != 1:
        raise SystemExit(f"{schema_path}: replace_schema return anchor not unique")
    branch = (
        "            if legacy_schema_names[name] then\n"
        "                return prefix .. target_schema\n"
        "            end\n"
    )
    text = text.replace(branch_anchor, branch + branch_anchor, 1)
    schema_path.write_text(text, encoding="utf-8")

    # 5. Input-type marker: value becomes the new stem, comment the new name.
    _replace(shared / WANXIANG_LUA, f'"{legacy_stem}"', f'"{NEW_STEM}"', expect=1)
    _replace(shared / WANXIANG_LUA, legacy, NEW_NAME, expect=1)

    # 6. Statistics: map key becomes the new stem, label the new name.
    _replace_regex(shared / STATS_LUA, re.escape(legacy_stem) + "=", NEW_STEM + "=", expect=1)
    _replace(shared / STATS_LUA, legacy, NEW_NAME, expect=1)

    # 7. Final sweep: the old name and old code survive only in the two
    #    intentional compatibility spots inside set_schema.lua.
    for rel in [ALGEBRA, WANXIANG_LUA, STATS_LUA, *CUSTOM_TEMPLATES]:
        text = (shared / rel).read_text(encoding="utf-8")
        if legacy in text or legacy_stem in text:
            raise SystemExit(f"{shared / rel}: legacy name/code still present after patch")
    patched = schema_path.read_text(encoding="utf-8")
    if patched.count(f'"{legacy}"') != 1:
        raise SystemExit(f"{schema_path}: legacy name must appear exactly once (migration key)")
    if patched.count(f'"{legacy_code}"') != 1:
        raise SystemExit(f"{schema_path}: legacy code must appear exactly once (compat alias)")
    if patched.count(NEW_NAME) != 2:
        raise SystemExit(f"{schema_path}: expected 2 generic-name values (alias + new code)")
    if patched.count(f'"{NEW_CODE}"') != 1:
        raise SystemExit(f"{schema_path}: new code must appear exactly once")
    print("patched: algebra + 4 custom templates + set_schema + wanxiang + statistics")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
