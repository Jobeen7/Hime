#!/usr/bin/env bash
# Foxlet 重编版 AAR 的构建记录与核对脚本（P2-6）。
#
# 背景：仓内 app/libs/foxlet-v0.5.0.aar 是打过 preload 补丁的重编版，
# 不是上游原版：上游 yinvoke/foxlet-translate v0.5.0（构建提交
# 0eff2a15032362115848a496ce1df8ed9fc68650）的 Kotlin 层用 Kotlin
# 2.2.10 重编，并新增 Translator.preload(LocalModel)（只加载模型、
# 不翻译占位文本）；原生库与清单逐字节一致，classes.jar 由 456047
# 字节变为 461923 字节，其余类仅 Kotlin 重编导致的 lambda 编号漂移。
# 上游原版 AAR SHA-256 与本仓重编版 SHA-256 登记在
# THIRD_PARTY_NOTICES.md「离线翻译」一节与 tools/verify_release.sh。
#
# 诚实说明：preload 补丁的原文未随上次重编留存（本脚本入库时仓内
# 只有结果 AAR）。因此 rebuild 模式按以下规则行事——补丁文件
# tools/foxlet-preload.patch 在位时照此重编；不在位时明确失败并
# 退出，不静默产出“近似” AAR；换版时须按 THIRD_PARTY_NOTICES.md
# 本节记载重新实现该补丁、落盘后再重编。
#
# 用法（均在仓库根运行）：
#   tools/rebuild-foxlet-aar.sh verify [上游原版 AAR 路径]
#       核对仓内 AAR 的 SHA-256 与 EXPECTED_FOXLET_AAR_SHA256 一致；
#       给出上游原版 AAR 时，另逐字节比对 jni 原生库与
#       AndroidManifest.xml，并报告 classes.jar 的大小变化。
#   tools/rebuild-foxlet-aar.sh rebuild <上游源码目录> [输出 AAR 路径]
#       在上游源码目录应用 tools/foxlet-preload.patch，用 Kotlin
#       2.2.10 重编 Kotlin 层后打包；产物须经 verify 核对并由操作员
#       显式覆盖入库，同时更新 EXPECTED_FOXLET_AAR_SHA256 与
#       THIRD_PARTY_NOTICES.md 的登记值。
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
AAR="$REPO_ROOT/app/libs/foxlet-v0.5.0.aar"
PATCH="$REPO_ROOT/tools/foxlet-preload.patch"
UPSTREAM_COMMIT="0eff2a15032362115848a496ce1df8ed9fc68650"
UPSTREAM_AAR_SHA256="5dbb384907d69c2aba129fd15dba30dda94ede0fa556dc6a167d041ee479ec0e"
UPSTREAM_CLASSES_JAR_BYTES=456047
REBUILT_CLASSES_JAR_BYTES=461923
KOTLIN_VERSION="2.2.10"

usage() { echo "usage: $0 verify [upstream-aar] | rebuild <upstream-src-dir> [out-aar]" >&2; exit 2; }

do_verify() {
    [ -f "$AAR" ] || { echo "[FAIL] AAR not found: $AAR" >&2; exit 1; }
    local fail=0 got want
    got="$(sha256sum "$AAR" | cut -d' ' -f1)"
    want="$(grep -E '^EXPECTED_FOXLET_AAR_SHA256=' "$REPO_ROOT/tools/verify_release.sh" | cut -d'"' -f2)"
    if [ "$got" = "$want" ]; then
        echo "[PASS] foxlet AAR SHA-256 matches verify_release.sh ($got)"
    else
        echo "[FAIL] foxlet AAR SHA-256 got=$got want=$want" >&2
        fail=1
    fi
    echo "upstream: yinvoke/foxlet-translate v0.5.0 @ $UPSTREAM_COMMIT"
    echo "upstream original AAR SHA-256: $UPSTREAM_AAR_SHA256"
    local upstream="${1:-}"
    if [ -n "$upstream" ]; then
        [ -f "$upstream" ] || { echo "[FAIL] upstream AAR not found: $upstream" >&2; exit 1; }
        local got_up
        got_up="$(sha256sum "$upstream" | cut -d' ' -f1)"
        [ "$got_up" = "$UPSTREAM_AAR_SHA256" ] \
            && echo "[PASS] upstream AAR SHA-256 matches recorded value" \
            || { echo "[FAIL] upstream AAR SHA-256 got=$got_up want=$UPSTREAM_AAR_SHA256" >&2; fail=1; }
        local tmp
        tmp="$(mktemp -d)"
        trap 'rm -rf "$tmp"' EXIT
        unzip -o -q "$AAR" -d "$tmp/rebuilt"
        unzip -o -q "$upstream" -d "$tmp/upstream"
        local f
        for f in $(cd "$tmp/upstream" && find jni AndroidManifest.xml -type f); do
            cmp -s "$tmp/upstream/$f" "$tmp/rebuilt/$f" \
                && echo "[PASS] byte-identical vs upstream: $f" \
                || { echo "[FAIL] differs from upstream: $f" >&2; fail=1; }
        done
        local up_size re_size
        up_size="$(stat -c%s "$tmp/upstream/classes.jar")"
        re_size="$(stat -c%s "$tmp/rebuilt/classes.jar")"
        echo "classes.jar bytes: upstream=$up_size rebuilt=$re_size (recorded $UPSTREAM_CLASSES_JAR_BYTES -> $REBUILT_CLASSES_JAR_BYTES)"
        [ "$up_size" -eq "$UPSTREAM_CLASSES_JAR_BYTES" ] && [ "$re_size" -eq "$REBUILT_CLASSES_JAR_BYTES" ] \
            || { echo "[WARN] classes.jar size differs from recorded values" >&2; }
    else
        echo "(pass an upstream original AAR to also byte-compare jni libs + manifest)"
    fi
    [ "$fail" -eq 0 ] && echo "VERIFY OK" && return 0
    return 1
}

do_rebuild() {
    local src="${1:-}" out="${2:-$REPO_ROOT/app/libs/foxlet-v0.5.0.aar}"
    [ -n "$src" ] || usage
    [ -f "$PATCH" ] || {
        echo "error: preload patch not retained: $PATCH missing." >&2
        echo "The patch adds suspend fun Translator.preload(LocalModel)" >&2
        echo "(loads the model only, no placeholder translation; see" >&2
        echo "THIRD_PARTY_NOTICES.md 'Offline translation' section)." >&2
        echo "Re-implement it from that record, save it as $PATCH," >&2
        echo "then re-run rebuild. Refusing to produce an unpatched AAR." >&2
        exit 1
    }
    [ -d "$src" ] || { echo "error: upstream src dir not found: $src" >&2; exit 1; }
    echo "Applying $PATCH in $src ..."
    (cd "$src" && git apply --check "$PATCH" && git apply "$PATCH")
    echo "Rebuild the Kotlin layer with Kotlin $KOTLIN_VERSION, then package"
    echo "the AAR to $out (upstream build: see foxlet-translate README)."
    echo "Then run: $0 verify <upstream-original-aar>"
    echo "and update EXPECTED_FOXLET_AAR_SHA256 + THIRD_PARTY_NOTICES.md."
}

case "${1:-}" in
    verify) do_verify "${2:-}" ;;
    rebuild) do_rebuild "${2:-}" "${3:-}" ;;
    *) usage ;;
esac
