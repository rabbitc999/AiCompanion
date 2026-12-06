#!/usr/bin/env bash
# 拉取 llama.cpp 源码到 third_party/（不进仓库，体积太大）。
#
# 用法：
#   tools/fetch_llama.sh            # 用默认 tag
#   tools/fetch_llama.sh b13024     # 指定 tag/commit
#
# 为什么要固定 tag：llama.h 的 API 在小版本之间会改名（比如 batch/process 这套新接口），
# 不固定的话某天重新拉一次就可能编不过。
set -euo pipefail

TAG="${1:-b13024}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/third_party/llama.cpp"

if [ -d "$DEST/.git" ]; then
  echo "已存在 $DEST，切换到 $TAG"
  git -C "$DEST" fetch --depth 1 origin "refs/tags/$TAG:refs/tags/$TAG" || true
  git -C "$DEST" checkout -q "$TAG"
else
  mkdir -p "$ROOT/third_party"
  git clone --depth 1 --branch "$TAG" https://github.com/ggerganov/llama.cpp "$DEST"
fi

echo "完成：$(git -C "$DEST" describe --tags --always)"
