#!/usr/bin/env bash
# 可复现打包 app/src/main/assets/resource.zip（内置万象方案）。
#
# 流程：下载官方 lite zip（见下方缓存说明）→ 校验大小与 sha256 →
# 解压（官方包为根目录平铺）→ 整体放入 shared/ → 用本目录八个适配
# 文件覆盖 shared/ 同名文件 → 布局名与分发名中性化补丁（patch-upstream-names.py：
# 上游一个双拼布局名与切换码含第三方名，改通用名与新码、旧码留兼容别名，
# 见 README.md 第七处适配；两 lua 的分发名映射／分支字面量／注释与符号表
# 来源注释、代数表作者链接一并中性化，见第八处适配；文本不符即失败）→
# 剔除 Android 永不读的上游文件（桌面配置、README.md、未启用的
# wanxiang_t9i.schema.yaml，见第八处适配）→ 加入 model/predict.marisa
# （本目录受控文件 predict.marisa，官方 lite 包不含此文件，取后按
# MARISA_SHA256 校验，不符即停）→ 以固定排序、固定时间戳打包 → 输出
# 成品路径与 sha256 → 重算 resource-manifest.json（P3-5：清单与 zip
# 是一对，打完包即同步重算，不靠人工记得跑）。
#
# 上游 zip 缓存（P3-15）：默认每次现打现下，无缓存；上游撤下对应
# 版本资产即无法重建（pin 死版本的固有代价）。置
# HIME_UPSTREAM_CACHE_DIR=<目录> 可启用本地缓存：已校验通过的上游
# zip 会存一份，下次同 VERSION 时先验缓存（大小+sha256 双验，不符
# 即重新下载），不符或缺失再走网络。CI 侧如需跨运行缓存，建议由
# 工作流用 actions/cache 缓存该目录，key 含 VERSION 与
# EXPECTED_SHA256（工作流文件不在本次改动范围，见报回）。
#
# 依赖：bash、curl、python3（大小与 sha256 均走 python3，不依赖 GNU
# coreutils，macOS 可直接运行）。
#
# 用法：bash tools/wanxiang-builtin/build-resource.sh
# 换官方版本时只改下面 VERSION / EXPECTED_SIZE / EXPECTED_SHA256
# 三处（新版资产的 size 与 digest 可从 GitHub release API 的资产
# 列表读取），并同步核对六处适配是否仍成立（见 README.md）。
set -euo pipefail

# P3-G：python3 是本脚本的硬依赖（大小与 sha256 均走 python3），
# 缺失时在此明确报错，不等第一次调 python3 才含糊失败。
command -v python3 >/dev/null 2>&1 || { echo "[FAIL] python3 not found (build-resource.sh requires python3)" >&2; exit 1; }

VERSION="v18.1.14"
ASSET="rime-wanxiang-lite.zip"
URL="https://github.com/amzxyz/rime-wanxiang/releases/download/${VERSION}/${ASSET}"
EXPECTED_SIZE=24011843
EXPECTED_SHA256="aa23abaa80187d17cb1f23e4cad48ddae69c8f5ccc286b1479ceb3b3e84e6792"
# model/predict.marisa 的登记 sha256（与 README.md「model/ 的来源」一致）
MARISA_SHA256="bcd55c3e7b149a5611cde4d027781710f50533c90e67ab9fc7824e96ff62701d"

sha256_of() {
    python3 -c 'import hashlib, sys; print(hashlib.sha256(open(sys.argv[1], "rb").read()).hexdigest())' "$1"
}
file_size() {
    python3 -c 'import os, sys; print(os.path.getsize(sys.argv[1]))' "$1"
}

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
OUT="${REPO_ROOT}/app/src/main/assets/resource.zip"

WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}"' EXIT

echo "下载 ${URL}"
CACHE_FILE=""
[ -n "${HIME_UPSTREAM_CACHE_DIR:-}" ] && CACHE_FILE="${HIME_UPSTREAM_CACHE_DIR}/${ASSET}"
if [ -n "$CACHE_FILE" ] && [ -f "$CACHE_FILE" ]; then
    cp "$CACHE_FILE" "${WORK}/${ASSET}"
    echo "命中本地缓存：${CACHE_FILE}（仍按大小与 sha256 双验）"
else
    curl -fL --retry 3 -o "${WORK}/${ASSET}" "${URL}"
fi

ACTUAL_SIZE="$(file_size "${WORK}/${ASSET}")"
if [ "${ACTUAL_SIZE}" != "${EXPECTED_SIZE}" ]; then
    echo "大小不符：期望 ${EXPECTED_SIZE}，实际 ${ACTUAL_SIZE}" >&2
    exit 1
fi
ACTUAL_SHA256="$(sha256_of "${WORK}/${ASSET}")"
if [ "${ACTUAL_SHA256}" != "${EXPECTED_SHA256}" ]; then
    echo "sha256 不符：期望 ${EXPECTED_SHA256}，实际 ${ACTUAL_SHA256}" >&2
    exit 1
fi
echo "官方包校验通过：${ACTUAL_SHA256}"
if [ -n "${HIME_UPSTREAM_CACHE_DIR:-}" ]; then
    mkdir -p "${HIME_UPSTREAM_CACHE_DIR}"
    cp "${WORK}/${ASSET}" "$CACHE_FILE"
fi

mkdir -p "${WORK}/tree/shared"
python3 - "${WORK}/${ASSET}" "${WORK}/tree/shared" <<'PY'
import sys, zipfile
src, dest = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(src) as z:
    z.extractall(dest)
PY

# 适配的载体：本目录八文件覆盖 shared/ 同名文件
for f in default.yaml wanxiang_t9.schema.yaml wanxiang_lite.schema.yaml wanxiang_english.schema.yaml wanxiang_mixedcode.schema.yaml wanxiang_14key.schema.yaml wanxiang_15key.schema.yaml wanxiang_17key.schema.yaml; do
    cp "${SCRIPT_DIR}/${f}" "${WORK}/tree/shared/${f}"
done

# 布局名中性化（第七处适配）与分发名中性化（第八处适配）：对刚解压的
# 上游树跑补丁，旧名与旧码由脚本从已改名的适配源推导，不符即失败，
# 不静默出包。
python3 "${SCRIPT_DIR}/patch-upstream-names.py" "${WORK}/tree/shared" "${SCRIPT_DIR}"

# 第八处适配后半：Android 永不读的上游文件不进成品包——桌面端配置
# （顶格 shared/*.yaml 中非引擎集者，文件名不拼写，按
# gen_resource_manifest.is_skipped 同口径在打包时跳过，见下）、上游
# 说明 README.md，以及未启用方案 wanxiang_t9i.schema.yaml
# （default.yaml 的 schema_list 未含它，方案集以 schema_list 为准，
# 见 SchemeDisk；用户自带 t9i 文件的导入映射在 SchemeImport.kt，
# 不受 bundled 文件缺失影响）。
rm -f "${WORK}/tree/shared/README.md" \
    "${WORK}/tree/shared/wanxiang_t9i.schema.yaml"

# model/predict.marisa 取自本目录受控文件（官方 lite 包没有 model/）；
# 文件缺失时直接失败，不静默产出残包
mkdir -p "${WORK}/tree/model"
if [ ! -f "${SCRIPT_DIR}/predict.marisa" ]; then
    echo "缺少本目录 predict.marisa，无法打包" >&2
    exit 1
fi
cp "${SCRIPT_DIR}/predict.marisa" "${WORK}/tree/model/predict.marisa"

# 取出的 predict.marisa 必须与登记值一致，任何内容不符都不进新包
MARISA_ACTUAL_SHA256="$(sha256_of "${WORK}/tree/model/predict.marisa")"
if [ "${MARISA_ACTUAL_SHA256}" != "${MARISA_SHA256}" ]; then
    echo "predict.marisa sha256 不符：登记 ${MARISA_SHA256}，实际 ${MARISA_ACTUAL_SHA256}" >&2
    exit 1
fi
echo "predict.marisa 校验通过：${MARISA_ACTUAL_SHA256}"

# 固定排序 + 固定时间戳（1980-01-01，zip 纪元）+ 不写额外字段，
# 同输入必得同 sha256 的成品。桌面端配置文件按
# gen_resource_manifest.is_skipped 同口径在打包时跳过（只对文件条目
# 用该规则——目录条目名尾带斜杠会误判；规则只有一份，不另写）。
python3 - "${WORK}/tree" "${WORK}/resource.zip" "${SCRIPT_DIR}/.." <<'PY'
import os, sys, zipfile
tree, out = sys.argv[1], sys.argv[2]
sys.path.insert(0, sys.argv[3])
from gen_resource_manifest import is_skipped
entries = []
for root, dirs, files in os.walk(tree):
    for name in dirs + files:
        full = os.path.join(root, name)
        arc = os.path.relpath(full, tree)
        entries.append((arc, full, os.path.isdir(full)))
entries.sort(key=lambda e: e[0])
FIXED = (1980, 1, 1, 0, 0, 0)
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for arc, full, is_dir in entries:
        if not is_dir and is_skipped(arc):
            continue
        info = zipfile.ZipInfo(arc + "/" if is_dir else arc, FIXED)
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = (0o40755 if is_dir else 0o100644) << 16
        if is_dir:
            z.writestr(info, b"")
        else:
            with open(full, "rb") as fh:
                z.writestr(info, fh.read())
PY

cp "${WORK}/resource.zip" "${OUT}"
echo "成品：${OUT}"
echo "成品 sha256：$(sha256_of "${OUT}")（换包后同步登记到 README.md「当前成品登记」）"

# P3-5：打完包即重算清单（清单与 zip 是一对，生成逻辑只有一份，
# 在 tools/gen_resource_manifest.py），不靠人工记得跑。
python3 "${SCRIPT_DIR}/../gen_resource_manifest.py" "${OUT}"
