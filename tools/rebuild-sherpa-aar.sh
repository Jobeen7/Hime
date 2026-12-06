#!/usr/bin/env bash
# sherpa-onnx 自编 AAR 的构建记录与校验脚本（P2-6）。
#
# 背景：仓内 app/libs/sherpa-onnx-1.13.5-qnn.aar 不是上游预编译版，
# 而是 Hime 从 sherpa-onnx 官方 v1.13.5 源码自行构建的关 TTS 版
# （替换上游开启语音合成的预编译版本）。构建参数与校验结论登记在
# THIRD_PARTY_NOTICES.md「sherpa-onnx 库内嵌的组件」一节；本脚本
# 把构建命令与校验扫描落盘，换版时按此复现。
#
# 用法（均在仓库根运行）：
#   tools/rebuild-sherpa-aar.sh check
#       只校验：对仓内 AAR 的三库做字符串全量扫描——espeak-ng /
#       piper-phonemize / phonemize 相关字符串须为 0（关 TTS 的
#       证据），kaldi-native-fbank 相关字符串亦须为 0（见
#       THIRD_PARTY_NOTICES.md，该库未检出，不随包分发）。
#       另核 AAR sha256 与 tools/verify_release.sh 的
#       EXPECTED_SHERPA_AAR_SHA256 一致。check 不写任何文件。
#   tools/rebuild-sherpa-aar.sh build [sherpa-onnx 源码目录]
#       从源码构建：需要 NDK 28.2.13676358（ANDROID_NDK_HOME 或
#       $ANDROID_HOME/ndk/28.2.13676358）与联网。未传源码目录时
#       按 SHERPA_COMMIT 取 v1.13.5 对应提交到临时目录（按 commit
#       取源码，不按 tag：标签可移，commit 即内容寻址）。
#       构建命令即 THIRD_PARTY_NOTICES.md 登记的那一组；产物经
#       check 扫描通过后才提示覆盖 app/libs 下的 AAR（覆盖本身
#       仍由操作员显式执行，并同步更新 EXPECTED_SHERPA_AAR_SHA256
#       与 app/build.gradle.kts 注释）。
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
AAR="$REPO_ROOT/app/libs/sherpa-onnx-1.13.5-qnn.aar"
# v1.13.5 指向的提交（轻量标签，直接指提交；git ls-remote 与
# GitHub API 双重核实：3dc7c569f31ca2cd4a20ed6f7db780327e6714c5，
# "Release v1.13.5 (#3863)"，2026-08-11）。
SHERPA_COMMIT="3dc7c569f31ca2cd4a20ed6f7db780327e6714c5"
SHERPA_REPO="https://github.com/k2-fsa/sherpa-onnx.git"
# 构建参数（THIRD_PARTY_NOTICES.md 登记值，改一处须同步另一处）：
#   SHERPA_ONNX_ENABLE_TTS=OFF（关语音合成，消解 espeak-ng 的 GPL 义务）
#   SHERPA_ONNX_ENABLE_C_API=ON
#   SHERPA_ONNX_ENABLE_QNN=OFF（QNN 运行时不随包分发）
#   NDK 28.2.13676358；libonnxruntime.so（1.27.1）与 AAR 其余内容
#   （classes.jar 等）保持上游原样、未改动。

usage() { echo "usage: $0 check | build [sherpa-onnx-src-dir]" >&2; exit 2; }

# 对 .so 做“字符串全量扫描”：用 strings 取全部可打印串，再按精确
# 词形计数。注意 "Speaker" 一词含 "espeak" 子串（如
# OfflineSpeakerDiarization），故不用裸 espeak 匹配，须用
# espeak-ng / libespeak 等精确词形，否则误报。
scan_so() { # scan_so <so-path-in-aar>
    local so="$1" fail=0
    local strings_out
    strings_out="$(unzip -p "$AAR" "jni/arm64-v8a/$so" | strings)"
    for pat in "espeak-ng" "libespeak" "piper-phonemize" "phonemize"; do
        local n
        n="$(echo "$strings_out" | grep -c "$pat" || true)"
        if [ "$n" -ne 0 ]; then
            echo "[FAIL] $so: '$pat' strings=$n (expected 0; TTS not off?)" >&2
            fail=1
        fi
    done
    for pat in "fbank" "kaldi-native-fbank" "kaldi_native_fbank"; do
        local n
        n="$(echo "$strings_out" | grep -c "$pat" || true)"
        if [ "$n" -ne 0 ]; then
            echo "[FAIL] $so: '$pat' strings=$n (kaldi-native-fbank unexpected)" >&2
            fail=1
        fi
    done
    return "$fail"
}

do_check() {
    [ -f "$AAR" ] || { echo "[FAIL] AAR not found: $AAR" >&2; exit 1; }
    local fail=0
    for so in libsherpa-onnx-jni.so libsherpa-onnx-c-api.so libsherpa-onnx-cxx-api.so; do
        scan_so "$so" || fail=1
    done
    local got
    got="$(sha256sum "$AAR" | cut -d' ' -f1)"
    local want
    want="$(grep -E '^EXPECTED_SHERPA_AAR_SHA256=' "$REPO_ROOT/tools/verify_release.sh" | cut -d'"' -f2)"
    if [ "$got" = "$want" ]; then
        echo "[PASS] sherpa AAR SHA-256 matches verify_release.sh ($got)"
    else
        echo "[FAIL] sherpa AAR SHA-256 got=$got want=$want" >&2
        fail=1
    fi
    if [ "$fail" -eq 0 ]; then
        echo "CHECK OK: no TTS/fbank strings in sherpa .so files"
        return 0
    fi
    return 1
}

do_build() {
    local src="${1:-}"
    local work=""
    if [ -z "$src" ]; then
        work="$(mktemp -d)"
        trap 'rm -rf "$work"' EXIT
        # 按 commit 取源码，不按 tag 克隆：标签可移，commit 即内容寻址
        #（与 install-deps.sh 全部依赖钉死到具体 commit 同口径）。
        git init -q "$work/sherpa-onnx"
        git -C "$work/sherpa-onnx" remote add origin "$SHERPA_REPO"
        git -C "$work/sherpa-onnx" fetch --depth 1 origin "$SHERPA_COMMIT"
        git -C "$work/sherpa-onnx" checkout -q "$SHERPA_COMMIT"
        [ "$(git -C "$work/sherpa-onnx" rev-parse HEAD)" = "$SHERPA_COMMIT" ] \
            || { echo "error: sherpa source HEAD != SHERPA_COMMIT $SHERPA_COMMIT" >&2; exit 1; }
        src="$work/sherpa-onnx"
    fi
    [ -x "$src/build-android-arm64-v8a.sh" ] || {
        echo "error: $src/build-android-arm64-v8a.sh not found" >&2; exit 1; }
    local ndk="${ANDROID_NDK_HOME:-${ANDROID_HOME:-}/ndk/28.2.13676358}"
    [ -d "$ndk" ] || {
        echo "error: NDK 28.2.13676358 not found (set ANDROID_NDK_HOME)" >&2; exit 1; }
    cd "$src"
    SHERPA_ONNX_ENABLE_TTS=OFF \
    SHERPA_ONNX_ENABLE_C_API=ON \
    SHERPA_ONNX_ENABLE_QNN=OFF \
    ANDROID_NDK="$ndk" \
    ./build-android-arm64-v8a.sh
    echo "build done. Self-built AAR is under $src/build-android-arm64-v8a/"
    echo "Next: copy it over $AAR ONLY after tools/rebuild-sherpa-aar.sh check"
    echo "passes on the new file, then update EXPECTED_SHERPA_AAR_SHA256 in"
    echo "tools/verify_release.sh and the sha comment in app/build.gradle.kts."
}

case "${1:-}" in
    check) do_check ;;
    build) do_build "${2:-}" ;;
    *) usage ;;
esac
