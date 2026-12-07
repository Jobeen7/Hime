#!/usr/bin/env bash
# Hime 发版验包（Q19 固化）：把逐版人工核对的验包清单收编为确定性检查。
# 每项对应一次真实事故或一条发版铁律：
#   1. 版本名/版本号   —— debug 包误当正式版、版本名低于已发布预览版
#   2. 签名指纹        —— 持久签名 key 唯一，覆盖安装靠它
#   3. resource.zip 哈希 —— 内置万象包被误换/漏换时整包功能回归
#   4. sherpa 三库字节  —— 自编关 TTS 库被官方 AAR 覆盖回退（GPL 标记回归）
#   5. dex 名单         —— native 按名查找的方法/类被 R8 改名即闪退
#                         （v1.0.986 教训）；已删符号残留说明删除未落盘
#   6. resource 清单     —— 清单与 resource.zip 必须成对（见生成器 --check）
#   7. foxlet/sherpa AAR —— 仓内 AAR 的 SHA-256 须与常量一致（防误换/篡改）
#   8. 动态查表资源存活 —— LauncherIcon 动态查表的 42 中文名与 42 图标图
#                         须在 APK 资源表内（防 shrinkResources 剥掉）
#   9. 构建类型与风味   —— 发版包须为 full 风味 release 包：不可调试、
#                         包名无 .debug 后缀、含 INTERNET 权限
#
# 用法：tools/verify_release.sh <apk> <versionName> <versionCode> [buildTools] [javaHome]
#   [--allow-missing-manifest]
#   可选第 4、5 位参数覆盖工具路径；不传时依次看环境变量 BUILDTOOLS /
#   JAVA_HOME，再从 ANDROID_HOME 推导，最后试本机常见 SDK/JDK 位置；
#   都找不到时明确报错退出，不用失效的绝对路径静默跑下去。
#   脚本开头 cd 到仓库根（自身所在目录的上级，或 HIME_REPO_ROOT），
#   不再假定调用方 CWD=仓库根；MANIFEST/SRC_ZIP 一律按仓库根取。
#   第 6 项（resource 清单）缺文件时默认 [FAIL]；人工本地验旧包如需
#   跳过，显式加 --allow-missing-manifest。
#   versionName/versionCode 必须显式传入（即本次要发布的版本），不许缺省：
#   缺省时脚本会按当前 checkout 的 app/build.gradle.kts 取期望版本，
#    checkout 与待验包版本不一致时，旧包会因“与旧 checkout 一致”
#   而被放行——期望版本只能来自操作员当次的发布意图，不能来自
#   checkout 的现成值。人工使用只多敲两个已知参数，调用方无脚本
#   依赖（仓内无脚本调用本文件），故选显式传参而非保留缺省。
#   期望签名指纹与 resource.zip 哈希为下方常量：换签名 key 或换内置
#   万象包时，必须同步更新这两个常量（更新本身就是一次显式决策）。
# 退出码：0 = 全部通过；1 = 有检查失败（逐行 [FAIL] 标出）。
set -uo pipefail

# P3-B：python3 是第 6 项（resource 清单 --check）的硬依赖，
# 缺失时在此明确报错，不等第 6 项才含糊失败。
command -v python3 >/dev/null 2>&1 || { echo "[FAIL] python3 not found (verify_release.sh requires python3)" >&2; exit 1; }

# P2-12：先定仓库根再做一切相对路径操作。HIME_REPO_ROOT 显式指定时
# 以它为准，否则取本脚本所在目录的上级（tools/ 的父目录即仓库根）。
REPO_ROOT="${HIME_REPO_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
cd "$REPO_ROOT" || { echo "[FAIL] cannot cd to repo root ($REPO_ROOT)"; exit 1; }

# --allow-missing-manifest 只影响第 6 项缺文件时的判定（见下）；位置
# 参数之前或之后均可写。
ALLOW_MISSING_MANIFEST=0
ARGS=()
for arg in "$@"; do
    if [ "$arg" = "--allow-missing-manifest" ]; then
        ALLOW_MISSING_MANIFEST=1
    else
        ARGS+=("$arg")
    fi
done
set -- "${ARGS[@]}"

APK="${1:?usage: verify_release.sh <apk> <versionName> <versionCode>}"
EXPECTED_VERSION_NAME="${2:?usage: verify_release.sh <apk> <versionName> <versionCode>}"
EXPECTED_VERSION_CODE="${3:?usage: verify_release.sh <apk> <versionName> <versionCode>}"
EXPECTED_SIGNER_SHA256="3b7c73facdfe4e2c53b6dc1aafe249662d2d5fd211a65ec6d938e118eb074c5a"
# 2026-11-28 修正：原常量 511831… 原常量与当前仓库签名不一致
# Hime 自有证书：CN=Hime, OU=Hime, O=Jobeen7, L=Shanghai, ST=Shanghai, C=CN。CI keystore 固定，包之间可覆盖升级。
EXPECTED_RESOURCE_SHA256="7ba8af28b164be7ec8f0c19e0470d537997ff5f191b50a04294447f9f3c6c911"
# 自编 sherpa-onnx 库（关 TTS）在 APK lib/arm64-v8a 下的未压缩字节数
EXPECTED_SHERPA_JNI=3514248
EXPECTED_SHERPA_CAPI=3265488
EXPECTED_SHERPA_CXXAPI=440744
# P2-2：仓内 sherpa-onnx 自编 AAR 的 SHA-256（实测
# app/libs/sherpa-onnx-1.13.5-qnn.aar；与 app/build.gradle.kts 注释
# 一致）。只核 .so 字节数拦不住同大小换包，故与 Foxlet 侧同口径，
# 发版时核 AAR 本身哈希；换 AAR 须同步更新。
EXPECTED_SHERPA_AAR_SHA256="49fb0cb0e8ff126471080886f47cae6e71fc253ce0e348036da4c7ca7dd74f3a"
# P1-7：仓内 Foxlet 重编版 AAR 的 SHA-256（上游原版 SHA 与补丁说明见
# app/build.gradle.kts 与 THIRD_PARTY_NOTICES.md；换版须同步更新）。
EXPECTED_FOXLET_AAR_SHA256="93a13a1a016c3a82aeae9f42cf1db88a9b39c31ff09410e4e4edff5df5567986"

# P3-3：工具路径不再写死发布机绝对路径。优先级：位置参数 >
# BUILDTOOLS/JAVA_HOME 环境变量 > ANDROID_HOME 推导 >
# 本机常见位置；全部落空时明确报错，不用不存在的路径继续跑。
# 构建工具版本与仓库锁定值一致（build-tools 37.0.0，见 CI）。
_pick_buildtools() {
    for cand in "$1" "${BUILDTOOLS:-}" \
        "${ANDROID_HOME:+$ANDROID_HOME/build-tools/37.0.0}" \
        "$HOME/android-sdk/build-tools/37.0.0" \
        "$HOME/workspace/toolchain/android-sdk/build-tools/37.0.0" \
        "/home/hatch/android-build/android-sdk/build-tools/37.0.0"; do
        [ -n "$cand" ] && [ -x "$cand/aapt" ] && [ -x "$cand/apksigner" ] \
            && { echo "$cand"; return 0; }
    done
    return 1
}
_pick_javahome() {
    for cand in "$1" "${JAVA_HOME:-}" \
        "$HOME/workspace/toolchain/jdk21" \
        "/home/hatch/android-build/jdk21"; do
        [ -n "$cand" ] && [ -x "$cand/bin/java" ] \
            && { echo "$cand"; return 0; }
    done
    return 1
}
# 位置参数优先于环境变量；不传位置参数时保留环境变量，不可先清空再查
# （旧写法 ${4:-}/${5:-} 会先把环境变量清掉再进 _pick_*，导致文档写明
# 的“环境变量”一级永远落空；Release run 47660922952 即因此在 runner
# 上找不到 JDK——runner 的 JDK 只由 JAVA_HOME 指向，硬编码的本机回落
# 路径在 runner 上不存在。BUILDTOOLS 当时靠 ANDROID_HOME 推导侥幸通过，
# 同一毛病一并修。）
BUILDTOOLS="${4:-${BUILDTOOLS:-}}"
if ! BUILDTOOLS="$(_pick_buildtools "$BUILDTOOLS")"; then
    echo "[FAIL] build-tools not found: pass as 4th arg, or set BUILDTOOLS / ANDROID_HOME (need build-tools/37.0.0 with aapt + apksigner)" >&2
    exit 1
fi
JAVA_HOME="${5:-${JAVA_HOME:-}}"
if ! JAVA_HOME="$(_pick_javahome "$JAVA_HOME")"; then
    echo "[FAIL] JDK not found: pass as 5th arg, or set JAVA_HOME (need bin/java)" >&2
    exit 1
fi
export PATH="$JAVA_HOME/bin:$PATH"
AAPT="$BUILDTOOLS/aapt"
APKSIGNER="$BUILDTOOLS/apksigner"

FAILURES=0
check() { # check <name> <0=pass> <detail>
    if [ "$2" -eq 0 ]; then
        echo "[PASS] $1 ($3)"
    else
        echo "[FAIL] $1 ($3)"
        FAILURES=$((FAILURES + 1))
    fi
}

[ -f "$APK" ] || { echo "[FAIL] apk exists ($APK not found)"; echo "VERDICT: FAILED"; exit 1; }
echo "== verify_release: $APK =="

# 1. 版本（aapt badging）
BADGING="$("$AAPT" dump badging "$APK" 2>/dev/null | head -1)"
GOT_NAME="$(echo "$BADGING" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")"
GOT_CODE="$(echo "$BADGING" | sed -n "s/.*versionCode='\([^']*\)'.*/\1/p")"
[ "$GOT_NAME" = "$EXPECTED_VERSION_NAME" ]
check "versionName" $? "got=$GOT_NAME expected=$EXPECTED_VERSION_NAME"
[ "$GOT_CODE" = "$EXPECTED_VERSION_CODE" ]
check "versionCode" $? "got=$GOT_CODE expected=$EXPECTED_VERSION_CODE"

# 2. 签名指纹（apksigner 证书 SHA-256）
GOT_SIGNER="$("$APKSIGNER" verify --print-certs "$APK" 2>/dev/null \
    | sed -n 's/.*certificate SHA-256 digest: //p' | head -1 | tr -d ' ')"
[ "$GOT_SIGNER" = "$EXPECTED_SIGNER_SHA256" ]
check "signer SHA-256" $? "got=$GOT_SIGNER"

# 3. resource.zip 哈希（APK 内 assets/resource.zip 与期望值比对）
TMPDIR_V="$(mktemp -d)"
trap 'rm -rf "$TMPDIR_V"' EXIT
unzip -o -q "$APK" "assets/resource.zip" -d "$TMPDIR_V"
GOT_RESOURCE="$(sha256sum "$TMPDIR_V/assets/resource.zip" | cut -d' ' -f1)"
[ "$GOT_RESOURCE" = "$EXPECTED_RESOURCE_SHA256" ]
check "resource.zip SHA-256" $? "got=$GOT_RESOURCE"

# 4. sherpa 三库字节（APK 内 lib/arm64-v8a 未压缩大小）+ AAR 本身哈希
#    （P2-2：字节数只防误换大小不同的库，同字节数不同内容的 AAR 仍
#    可通过，故与 Foxlet 侧同口径，加核仓内 AAR 的 SHA-256）。
lib_size() { unzip -l "$APK" "lib/arm64-v8a/$1" | awk -v n="$1" '$4 == "lib/arm64-v8a/" n {print $1}'; }
GOT_JNI="$(lib_size libsherpa-onnx-jni.so)"
GOT_CAPI="$(lib_size libsherpa-onnx-c-api.so)"
GOT_CXXAPI="$(lib_size libsherpa-onnx-cxx-api.so)"
[ "$GOT_JNI" = "$EXPECTED_SHERPA_JNI" ]
check "libsherpa-onnx-jni.so bytes" $? "got=$GOT_JNI expected=$EXPECTED_SHERPA_JNI"
[ "$GOT_CAPI" = "$EXPECTED_SHERPA_CAPI" ]
check "libsherpa-onnx-c-api.so bytes" $? "got=$GOT_CAPI expected=$EXPECTED_SHERPA_CAPI"
[ "$GOT_CXXAPI" = "$EXPECTED_SHERPA_CXXAPI" ]
check "libsherpa-onnx-cxx-api.so bytes" $? "got=$GOT_CXXAPI expected=$EXPECTED_SHERPA_CXXAPI"

# 4b. sherpa AAR 供应链（P2-2）：仓内自编 AAR 的 SHA-256 须与常量一致
#     （防误换／篡改），与 Foxlet 步同口径。
SHERPA_AAR="app/libs/sherpa-onnx-1.13.5-qnn.aar"
if [ -f "$SHERPA_AAR" ]; then
    GOT_SHERPA_AAR="$(sha256sum "$SHERPA_AAR" | cut -d' ' -f1)"
    [ "$GOT_SHERPA_AAR" = "$EXPECTED_SHERPA_AAR_SHA256" ]
    check "sherpa AAR SHA-256" $? "got=$GOT_SHERPA_AAR"
else
    check "sherpa AAR SHA-256" 1 "$SHERPA_AAR not found"
fi

# 5. dex 名单：native 按名查找的类/方法必须在（librime_jni/jni_env.h 的
#    FindClass/GetMethodID 清单 + proguard keep 的回调类）；已删符号必须不在。
#    proguard-rules.pro 里具名的 native 回调方法只有两个（Rime keep 段），
#    两者都在 PRESENT_REQUIRED 内：handleMessage 与 handleNativeNotification
#    （此前只列了后者，前者被 R8 改名/删除时脚本会漏报）。其余 keep 段
#    均为整类保留或构造器，类名本身已在名单内。
unzip -o -q "$APK" "classes*.dex" -d "$TMPDIR_V"
DEX_STRINGS="$(strings "$TMPDIR_V"/classes*.dex)"
PRESENT_REQUIRED="
Lcom/jobeen/hime/engine/rime/core/Rime;
Lcom/jobeen/hime/engine/rime/core/RimeConfig;
Lcom/jobeen/hime/engine/rime/core/RimeKeyEvent;
Lcom/jobeen/hime/engine/rime/core/CandidateProto;
Lcom/jobeen/hime/engine/rime/core/CommitProto;
Lcom/jobeen/hime/engine/rime/core/ContextProto;
Lcom/jobeen/hime/engine/rime/core/SyllableProto;
Lcom/jobeen/hime/engine/rime/core/CompositionProto;
Lcom/jobeen/hime/engine/rime/core/MenuProto;
Lcom/jobeen/hime/engine/rime/core/StatusProto;
Lcom/jobeen/hime/engine/rime/core/SchemaItem;
Lcom/jobeen/hime/engine/rime/data/opencc/OpenCCDictManager;
Lcom/jobeen/hime/engine/rime/data/userdict/UserDictManager;
Lcom/jobeen/hime/base/marisa/MarisaJNI;
handleMessage
handleNativeNotification
"
for sym in $PRESENT_REQUIRED; do
    # 不用 echo "$DEX_STRINGS" | grep -qF：DEX_STRINGS 约 1MB，grep -q
    # 命中即关管，echo 写满 64KB 管道缓冲后收 SIGPIPE（141）；set -o
    # pipefail 会把 141 当作整条管道的状态，命中反而判 FAIL。
    # [[ == ]] 纯 bash 匹配，无管道，无此问题。
    [[ "$DEX_STRINGS" == *"$sym"* ]]
    check "dex has $sym" $? "native-by-name lookup target"
done
ABSENT_REQUIRED="
volatileDropEq
isUnprotectedOverwrite
unprotectedOverwriteMessage
fetchRemoteState
tryReconcileLateFinal
mergedStateMatchesCurrent
amendLastSegment
"
for sym in $ABSENT_REQUIRED; do
    # 同上：不用 echo | grep -qF（SIGPIPE + pipefail 会把状态算错）。
    [[ "$DEX_STRINGS" != *"$sym"* ]]
    check "dex lacks $sym" $? "deleted symbol must not ship"
done

# 6. resource 清单一致性（resource-manifest.json 已入库、
#    resource.zip 被 gitignore）：清单与 zip 是一对，zip 一换
#    清单必须同步重算（见 tools/gen_resource_manifest.py）。
#    本项只校验、不写任何文件。校验逻辑只有一份，落在生成器
#    的 --check 模式（P3-5：此前此处内嵌 heredoc 复写同款跳过
#    规则，改一处忘另一处即误报/漏报）；此处只调它。
#    任一文件缺失时无法比对：默认 [FAIL]（发版场景下两者都应
#    存在——release 刚重打 zip，清单已入库）；人工本地验旧包
#    如需跳过，显式加 --allow-missing-manifest。
MANIFEST="app/src/main/assets/resource-manifest.json"
SRC_ZIP="app/src/main/assets/resource.zip"
if [ -f "$MANIFEST" ] && [ -f "$SRC_ZIP" ]; then
    MANIFEST_CHECK="$(python3 tools/gen_resource_manifest.py --check "$SRC_ZIP" "$MANIFEST" 2>&1)"
    MANIFEST_STATUS=$?
    check "resource-manifest matches resource.zip" "$MANIFEST_STATUS" "$MANIFEST_CHECK"
elif [ "$ALLOW_MISSING_MANIFEST" -eq 1 ]; then
    echo "[WARN] resource-manifest check skipped (manifest or resource.zip absent, --allow-missing-manifest)"
else
    check "resource-manifest matches resource.zip" 1 "manifest or resource.zip absent (manifest=$MANIFEST zip=$SRC_ZIP)"
fi

# 7. foxlet AAR 供应链（P1-7）：仓内重编版 AAR 的 SHA-256 须与常量一致
#    （防误换／篡改），且 APK 内须含 libfoxlet.so（缺失即离线翻译回归）。
#    只核对哈希与在位，不核字节数（无已发布 APK 实测值，不编造）。
FOXLET_AAR="app/libs/foxlet-v0.5.0.aar"
if [ -f "$FOXLET_AAR" ]; then
    GOT_FOXLET_AAR="$(sha256sum "$FOXLET_AAR" | cut -d' ' -f1)"
    [ "$GOT_FOXLET_AAR" = "$EXPECTED_FOXLET_AAR_SHA256" ]
    check "foxlet AAR SHA-256" $? "got=$GOT_FOXLET_AAR"
else
    check "foxlet AAR SHA-256" 1 "$FOXLET_AAR not found"
fi
GOT_FOXLET_SO="$(lib_size libfoxlet.so)"
[ -n "$GOT_FOXLET_SO" ] && [ "$GOT_FOXLET_SO" -gt 0 ]
check "APK has libfoxlet.so" $? "bytes=$GOT_FOXLET_SO"

# 8. 动态查表资源存活（P1-4）：LauncherIcon.displayName/iconRes 用
#    Resources.getIdentifier 动态查 hime_icon_<slug> 中文名与
#    mipmap/ic_<slug> 图标图，全仓无静态引用；isShrinkResources
#    默认会把两者全部剥掉，res/values/keep.xml 显式保留。本项用
#    aapt2 抽查 APK 资源表里 42 个中文名与 42 个图标图都在
#    （_round 变体不计入 42；任一计数不符即 [FAIL]）。
AAPT2="$BUILDTOOLS/aapt2"
if [ -x "$AAPT2" ]; then
    RES_DUMP="$("$AAPT2" dump resources "$APK" 2>/dev/null)"
    GOT_ICON_NAMES="$(echo "$RES_DUMP" | grep -o 'string/hime_icon_[a-z_0-9]*' | sort -u | wc -l)"
    GOT_ICON_IMGS="$(echo "$RES_DUMP" | grep -oE 'mipmap/ic_[a-z]+_(wbg|tile)_[a-z]+' | sort -u | wc -l)"
    [ "$GOT_ICON_NAMES" = "42" ]
    check "aapt2: 42 hime_icon_* strings present" $? "got=$GOT_ICON_NAMES"
    [ "$GOT_ICON_IMGS" = "42" ]
    check "aapt2: 42 mipmap ic_* icons present" $? "got=$GOT_ICON_IMGS"
else
    check "aapt2 present" 1 "$AAPT2 not executable"
fi
# 9. 构建类型与风味（P2-2）：发版包必须是 full 风味的 release 包——
#    不可调试、包名无 .debug 后缀、含 INTERNET 权限。offline 风味在
#    app/src/offline/AndroidManifest.xml 里以 tools:node="remove"
#    摘掉了 INTERNET，故该权限在位即 full 风味的旁证；debug 构建
#    带 applicationIdSuffix ".debug" 且 application-debuggable。
FULL_BADGING="$("$AAPT" dump badging "$APK" 2>/dev/null)"
# 同 dex 循环：不用 echo | grep -q（grep -q 早退 + SIGPIPE + pipefail
# 会把命中算成管道失败），用 [[ == ]] 直接匹配。
[[ "$FULL_BADGING" != *application-debuggable* ]]
check "not debuggable" $? "release build must not be debuggable"
GOT_PKG="$(echo "$BADGING" | sed -n "s/.*package: name='\([^']*\)'.*/\1/p")"
[ "$GOT_PKG" = "com.jobeen.hime" ]
check "package is release id" $? "got=$GOT_PKG expected=com.jobeen.hime"
PERMS="$("$AAPT" dump permissions "$APK" 2>/dev/null)"
[[ "$PERMS" == *android.permission.INTERNET* ]]
check "full flavor (INTERNET permission present)" $? "offline flavor removes INTERNET"

if [ "$FAILURES" -eq 0 ]; then
    echo "VERDICT: ALL PASS"
    exit 0
else
    echo "VERDICT: FAILED ($FAILURES check(s))"
    exit 1
fi
