#!/usr/bin/env python3
"""Neutralize one upstream shuangpin layout name at packaging time.

The upstream lite package names one shuangpin layout after a third-party
input method. Hime ships that layout under a generic name instead. The
rename touches only the files the switch path reads or shows:

  - shared/wanxiang_algebra.yaml: the layout's sections (one per profile)
    plus the two comments that name it;
  - shared/lua/wanxiang/set_input_types.lua: the switch-code map (the new code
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
(tools/wanxiang-builtin/wanxiang_mixedcode.schema.yaml) by diffing
its option list against the upstream template's list -- the first differing
entry is the old name, and the switch-code map entry carrying that name
gives the old code. Every replacement is counted and asserted; any
unexpected upstream text fails the build instead of silently shipping a
half-renamed package. Dictionary data files are never touched (their
entries are ordinary words, not layout names).

Distribution names (G6-P2-B) are neutralized the same way, without
spelling any of them either: wanxiang.lua names other distributions in
a frontend display-name table and in branch conditions that are dead
in Hime (Hime's distribution code name is always "Hime", which is not
in the table, and mobile detection here goes by data-directory path).
The table is emptied and the branch literals are matched structurally
(`code == "..."`) and replaced with one neutral key; the counts plus
a "never Hime" guard fail the build if upstream adds a branch.
Comments that name a distribution are cut at a fixed neutral anchor,
and the one upstream-project URL in the algebra comments is dropped
the same way.

Usage (from build-resource.sh, always on a freshly extracted tree):
  python3 patch-upstream-names.py <shared-dir> <overlay-dir>
"""

import re
import sys
from pathlib import Path

NEW_NAME = "通用双拼"
NEW_CODE = "/tysp"
NEW_STEM = "tysp"
# 分发名中性化的替换键（G6-P2-B）：与 Hime 的分发码名 "Hime" 永不相等，
# 故原分支在 Hime 内恒假，替换不改行为。
NEUTRAL_DIST = "hime-neutral"

ALGEBRA = "wanxiang_algebra.yaml"
SET_SCHEMA = "lua/wanxiang/set_input_types.lua"
WANXIANG_LUA = "lua/wanxiang/wanxiang.lua"
STATS_LUA = "lua/wanxiang/input_statistics.lua"
SYMBOLS_YAML = "wanxiang_symbols.yaml"
CUSTOM_TEMPLATES = [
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
    anchor = "wanxiang_algebra:/mixed/全拼"
    new_list = _option_list(overlay / "wanxiang_mixedcode.schema.yaml", anchor)
    old_list = _option_list(shared / "custom/wanxiang_mixedcode.custom.yaml", anchor)
    legacy = None
    for index, (old_item, new_item) in enumerate(zip(old_list, new_list)):
        if old_item != new_item:
            legacy = old_item
            if new_item != NEW_NAME:
                raise SystemExit(
                    f"first differing option is not the generic name: {new_item!r}"
                )
            # The overlapping rest of the two lists must continue to
            # match (either side may list further layouts the other
            # does not offer).
            overlap = min(len(new_list), len(old_list)) - index - 1
            if new_list[index + 1:index + 1 + overlap] != old_list[index + 1:index + 1 + overlap]:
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
    found, count = re.subn(pattern, new, text, flags=re.DOTALL)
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
    compat_line = f'    {key:<12} = "{NEW_NAME}",'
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
    branch_anchor = (
        "            if is_schema_name(name) then\n"
        "                matched = matched + 1\n"
        "                return prefix .. target_schema\n"
        "            end\n"
        "            return prefix .. name\n"
    )
    if text.count(branch_anchor) != 1:
        raise SystemExit(f"{schema_path}: replace_schema_content anchor not unique")
    branch = (
        "            if is_schema_name(name) or legacy_schema_names[name] then\n"
        "                matched = matched + 1\n"
        "                return prefix .. target_schema\n"
        "            end\n"
        "            return prefix .. name\n"
    )
    text = text.replace(branch_anchor, branch, 1)
    schema_path.write_text(text, encoding="utf-8")

    # 5. Input-type marker: value becomes the new stem, comment the new name.
    _replace(shared / WANXIANG_LUA, f'"{legacy_stem}"', f'"{NEW_STEM}"', expect=1)
    _replace(shared / WANXIANG_LUA, legacy, NEW_NAME, expect=1)

    # 6. Statistics: map key becomes the new stem, label the new name.
    _replace_regex(shared / STATS_LUA, re.escape(legacy_stem) + "=", NEW_STEM + "=", expect=1)
    _replace(shared / STATS_LUA, legacy, NEW_NAME, expect=1)

    # 7. Final sweep: the old name and old code survive only in the two
    #    intentional compatibility spots inside set_input_types.lua.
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

    # 8. Distribution-name neutralization (G6-P2-B). wanxiang.lua's
    #    frontend table maps other distributions' code names to display
    #    names and mobile flags; in Hime the lookup key is always the
    #    distribution code name ("Hime"), which is not in the table, so
    #    the entry is already nil here and mobile detection goes by
    #    data-directory path -- the whole table is dead and empties out.
    wanxiang_path = shared / WANXIANG_LUA
    _replace_regex(
        wanxiang_path,
        r"local frontends = \{.*?\n\}",
        "local frontends = {}",
        expect=1,
    )

    # 9. Distribution branch literals in wanxiang.lua: the
    #    special-desktop check compares the code name against three
    #    other distributions. All three are false in Hime; replacing
    #    each literal with the neutral key keeps the result identical.
    #    Guard: the count must stay three, and no literal may ever be
    #    Hime itself (that would flip the branch).
    literals = re.findall(r'code == "([^"]+)"', wanxiang_path.read_text(encoding="utf-8"))
    if len(literals) != 3:
        raise SystemExit(f"{wanxiang_path}: expected 3 code literals, found {len(literals)}")
    if any(literal.lower() == "hime" for literal in literals):
        raise SystemExit(f"{wanxiang_path}: code literal collides with Hime")
    _replace_regex(
        wanxiang_path,
        r'code == "[^"]+"',
        f'code == "{NEUTRAL_DIST}"',
        expect=3,
    )

    # 10. Remaining distribution names in wanxiang.lua: one dead
    #     display-name branch keyed by another app's data path (never
    #     taken in Hime), plus comments cut at fixed neutral anchors.
    _replace_regex(
        wanxiang_path,
        r'elseif user:find\("[^"]+", 1, true\) or shared:find\("[^"]+", 1, true\) then\n'
        r'            name = "[^"]+"',
        'elseif false then\n            name = "Rime"',
        expect=1,
    )
    _replace_regex(
        wanxiang_path,
        r"-- 一些 \S+ 版本在标识末尾带有零宽空格。",
        "-- 一些前端版本在标识末尾带有零宽空格。",
        expect=1,
    )
    #     - get_user_id workaround note: drop the "as <names>" clause.
    _replace_regex(
        wanxiang_path,
        r"---作为[^\n]*`rime_api\.get_user_id\(\)` 的一个 workaround",
        "--- `rime_api.get_user_id()` 的一个 workaround",
        expect=1,
    )
    #     - first reference link: an upstream pull-request URL; keep the
    #       note that a reference exists, drop the link itself.
    _replace_regex(
        wanxiang_path,
        r"---1\. https://github\.com/rime/[^\s]+",
        "---1. 上游相关拉取请求（链接已略去）",
        expect=1,
    )
    #     - regex-matcher rationale: drop the distribution clause, keep
    #       the "avoids an interface-triggered crash" gist.
    _replace_regex(
        wanxiang_path,
        r"-- 此做法缘起规避直接暴露的接口在一些Linux机型上导致[^，]*异常退出，",
        "-- 此做法缘起规避接口异常退出，",
        expect=1,
    )

    # 11. Symbols table provenance comment: the path names a desktop
    #     app; keep "derived from the system table", drop the path.
    _replace_regex(
        shared / SYMBOLS_YAML,
        r"# copy from /Library/Input Methods/[^\n]*",
        "# 符号表源自系统符号表",
        expect=1,
    )

    # 12. Algebra author-credit comments: the two identical lines point
    #     at an upstream project URL; keep the credit note, drop the URL.
    _replace_regex(
        shared / ALGEBRA,
        r"(  自然龙:  #原作者项目地址：) https://github\.com/[^\s]+",
        r"\1（地址略）",
        expect=2,
    )

    # 13. Positive re-check: wanxiang.lua now carries only the empty
    #     frontend table and the neutral distribution key.
    wanxiang_text = wanxiang_path.read_text(encoding="utf-8")
    if wanxiang_text.count("local frontends = {}") != 1:
        raise SystemExit(f"{wanxiang_path}: empty frontends table not found")
    if set(re.findall(r'code == "([^"]+)"', wanxiang_text)) != {NEUTRAL_DIST}:
        raise SystemExit(f"{wanxiang_path}: code literals are not all neutral")
    print("patched: algebra + 3 custom templates + set_input_types + wanxiang + statistics + symbols + dist names")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
