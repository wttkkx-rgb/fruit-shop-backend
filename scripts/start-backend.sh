#!/usr/bin/env bash
# 后端启动脚本（macOS / Linux / Git Bash）
#
# 用法：
#   1. 复制项目根目录的 .env.example 为 .env 并填入真实值
#   2. 执行：bash scripts/start-backend.sh
#
# 脚本只负责导出环境变量并调用 Maven，不修改任何持久化配置。

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="$(dirname "$SCRIPT_DIR")"
PROJECT_ROOT="$(dirname "$BACKEND_DIR")"

ENV_FILE="$PROJECT_ROOT/.env"

if [ -f "$ENV_FILE" ]; then
    echo "读取环境变量：$ENV_FILE"

    # 逐行导出，跳过空行与注释
    while IFS= read -r line || [ -n "$line" ]; do
        line="${line%$'\r'}"

        case "$line" in
            ''|'#'*) continue ;;
        esac

        key="${line%%=*}"
        value="${line#*=}"

        # 去掉首尾引号
        value="${value%\"}"; value="${value#\"}"
        value="${value%\'}"; value="${value#\'}"

        export "$key=$value"
    done < "$ENV_FILE"
else
    echo "未找到 $ENV_FILE，将直接使用当前环境变量。"
fi

# ---------- 校验必填项 ----------
if [ -z "${JWT_SECRET:-}" ]; then
    echo "错误：缺少 JWT_SECRET，请在 .env 中配置至少 32 字节的随机串。" >&2
    echo "生成方式：openssl rand -base64 48" >&2
    exit 1
fi

if [ "${#JWT_SECRET}" -lt 32 ]; then
    echo "错误：JWT_SECRET 过短（当前 ${#JWT_SECRET} 字符，至少需要 32）。" >&2
    exit 1
fi

if [ -z "${DEEPSEEK_API_KEY:-}" ]; then
    echo "提示：未配置 DEEPSEEK_API_KEY，AI 助手将运行在离线规则模式。"
fi

export MAVEN_OPTS="${MAVEN_OPTS:--Dfile.encoding=UTF-8}"

cd "$BACKEND_DIR"

MVN="${MVN_CMD:-mvn}"

echo "使用 Maven：$MVN"
exec "$MVN" spring-boot:run "$@"
