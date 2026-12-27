#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_ROOT="${ANDROID_SDK_ROOT:-/opt/android-sdk}"
BUILD_TOOLS="${SDK_ROOT}/build-tools/35.0.0"
ANDROID_JAR="${SDK_ROOT}/platforms/android-35/android.jar"

BUILD_DIR="${ROOT_DIR}/build"
DIST_DIR="${ROOT_DIR}/dist"
KEYSTORE_DIR="${ROOT_DIR}/keystore"
KEYSTORE_FILE="${ANTIGRAVITY_KEYSTORE_FILE:-${KEYSTORE_DIR}/antigravity-zh-overlay.p12}"
OUT_APK="${DIST_DIR}/AntigravityZhOverlay-v1.4.0.apk"
# 既有发布证书指纹：签名后强制校验，防止误用新密钥导致无法覆盖升级。
EXPECTED_CERT_SHA256="1120a3fa736c186f0a9c220148aa918b83def3ed4de8a520bd8f40c8aac6186d"

echo "==> [1/7] 清理构建目录"
rm -rf "${BUILD_DIR}"
mkdir -p "${BUILD_DIR}/test-classes" "${BUILD_DIR}/gen" "${BUILD_DIR}/classes" "${BUILD_DIR}/dex" "${DIST_DIR}" "${KEYSTORE_DIR}"

echo "==> [2/7] 运行纯 Java 核心引擎单元测试"
CORE_SOURCES=()
while IFS= read -r file; do
  CORE_SOURCES+=("${file}")
done < <(find "${ROOT_DIR}/app/src/main/java/io/antigravity/zhoverlay/core" -name "*.java" | sort)

javac -encoding UTF-8 -source 17 -target 17 \
  -d "${BUILD_DIR}/test-classes" \
  "${CORE_SOURCES[@]}" \
  "${ROOT_DIR}/tests/io/antigravity/zhoverlay/core/DictionaryEngineTest.java"

java -cp "${BUILD_DIR}/test-classes" \
  io.antigravity.zhoverlay.core.DictionaryEngineTest \
  "${ROOT_DIR}/app/src/main/assets/antigravity_glossary_zh_cn.json"

echo "==> [3/7] 使用 aapt2 编译并链接资源"
"${BUILD_TOOLS}/aapt2" compile \
  --dir "${ROOT_DIR}/app/src/main/res" \
  -o "${BUILD_DIR}/res.zip"

"${BUILD_TOOLS}/aapt2" link \
  -I "${ANDROID_JAR}" \
  --manifest "${ROOT_DIR}/app/src/main/AndroidManifest.xml" \
  -A "${ROOT_DIR}/app/src/main/assets" \
  --java "${BUILD_DIR}/gen" \
  -o "${BUILD_DIR}/unsigned.apk" \
  "${BUILD_DIR}/res.zip" \
  --auto-add-overlay

echo "==> [4/7] 编译 Android Java 源码"
JAVA_SOURCES=()
while IFS= read -r file; do
  JAVA_SOURCES+=("${file}")
done < <(find "${BUILD_DIR}/gen" "${ROOT_DIR}/app/src/main/java" -name "*.java" | sort)

javac -encoding UTF-8 -source 17 -target 17 \
  -classpath "${ANDROID_JAR}" \
  -d "${BUILD_DIR}/classes" \
  "${JAVA_SOURCES[@]}"

echo "==> [5/7] 使用 d8 生成 DEX 字节码"
CLASS_FILES=()
while IFS= read -r file; do
  CLASS_FILES+=("${file}")
done < <(find "${BUILD_DIR}/classes" -name "*.class" | sort)

"${BUILD_TOOLS}/d8" \
  --min-api 34 \
  --lib "${ANDROID_JAR}" \
  --output "${BUILD_DIR}/dex" \
  "${CLASS_FILES[@]}"

echo "==> [6/7] 注入 classes.dex 并执行 zipalign 4K 对齐（保留 resources.arsc 未压缩状态）"
python3 - "${BUILD_DIR}/unsigned.apk" "${BUILD_DIR}/dex/classes.dex" <<'PY'
import sys, zipfile
apk_path, dex_path = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk_path, "a", compression=zipfile.ZIP_DEFLATED) as zf:
    zf.write(dex_path, arcname="classes.dex")
PY

"${BUILD_TOOLS}/zipalign" -f -p 4 "${BUILD_DIR}/unsigned.apk" "${BUILD_DIR}/aligned.apk"

echo "==> [7/7] APK 签名（v1/v2/v3）与签名校验"
if [[ ! -f "${KEYSTORE_FILE}" ]]; then
  # 绝不自动生成新密钥：新证书会导致用户无法覆盖升级旧版。
  echo "错误：缺少发布签名文件 ${KEYSTORE_FILE}，请放入既有 antigravity-zh-overlay.p12 或通过 ANTIGRAVITY_KEYSTORE_FILE 指定路径后重试。" >&2
  exit 1
fi

"${BUILD_TOOLS}/apksigner" sign \
  --ks "${KEYSTORE_FILE}" \
  --ks-type PKCS12 \
  --ks-key-alias antigravity_zh \
  --ks-pass pass:android \
  --key-pass pass:android \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "${OUT_APK}" \
  "${BUILD_DIR}/aligned.apk"

"${BUILD_TOOLS}/apksigner" verify --verbose "${OUT_APK}"

ACTUAL_CERT_SHA256="$("${BUILD_TOOLS}/apksigner" verify --print-certs "${OUT_APK}" \
  | sed -n 's/.*certificate SHA-256 digest: //p' | head -n1 | tr -d '[:space:]')"
if [[ "${ACTUAL_CERT_SHA256}" != "${EXPECTED_CERT_SHA256}" ]]; then
  echo "错误：签名证书 SHA-256 不匹配（实际 ${ACTUAL_CERT_SHA256}），已中止发布。" >&2
  rm -f "${OUT_APK}"
  exit 1
fi
echo "==> 证书指纹校验通过: ${ACTUAL_CERT_SHA256}"

echo "==> 构建完成: ${OUT_APK} ($(du -h "${OUT_APK}" | cut -f1))"
