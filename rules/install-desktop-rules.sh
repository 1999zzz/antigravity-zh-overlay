#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MARKER_START="<!-- zh-cn-output-standard:start -->"
MARKER_END="<!-- zh-cn-output-standard:end -->"

GEMINI_DIR="${HOME}/.gemini"
RULES_DIR="${GEMINI_DIR}/config/rules"
TARGET_GEMINI="${GEMINI_DIR}/GEMINI.md"
TARGET_RULE="${RULES_DIR}/zh-cn-output.md"

mkdir -p "${GEMINI_DIR}" "${RULES_DIR}"

# 写入/更新模块化规则 zh-cn-output.md（独立文件，可安全幂等覆盖）
cp "${SCRIPT_DIR}/zh-cn-output.md" "${TARGET_RULE}"

# 幂等追加或更新 ~/.gemini/GEMINI.md（绝不覆盖用户原有其他规则）
if [[ ! -f "${TARGET_GEMINI}" ]]; then
  cp "${SCRIPT_DIR}/GEMINI.md" "${TARGET_GEMINI}"
  echo "已创建全局规则: ${TARGET_GEMINI}"
elif grep -qF "${MARKER_START}" "${TARGET_GEMINI}"; then
  python3 - "${TARGET_GEMINI}" "${SCRIPT_DIR}/GEMINI.md" "${MARKER_START}" "${MARKER_END}" <<'PY'
import sys
from pathlib import Path

target = Path(sys.argv[1])
source = Path(sys.argv[2])
start, end = sys.argv[3], sys.argv[4]

t_text = target.read_text(encoding="utf-8")
s_text = source.read_text(encoding="utf-8")
s_block = s_text[s_text.index(start):s_text.index(end) + len(end)]
new_text = t_text[:t_text.index(start)] + s_block + t_text[t_text.index(end) + len(end):]
target.write_text(new_text, encoding="utf-8")
PY
  echo "已更新全局规则区块: ${TARGET_GEMINI}"
else
  {
    echo ""
    cat "${SCRIPT_DIR}/GEMINI.md"
  } >> "${TARGET_GEMINI}"
  echo "已追加中文输出规则至: ${TARGET_GEMINI}"
fi

echo "已同步模块化规则: ${TARGET_RULE}"
echo "完成！新发起的桌面端或手机 Remote Control 会话将自动加载简体中文规则。"
