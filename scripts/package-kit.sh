#!/usr/bin/env bash
# 자료실 배포용 키트 묶음(teamai-kit.tar.gz, .sha256, install-kit.sh)을 만든다.
#   bash scripts/package-kit.sh <출력_디렉터리>
# - scripts/install-kit.sh가 복사하는 추적 파일과 scripts/install-kit.sh만 묶는다.
# - 로컬 키(.teamai/key), local.json, 아웃박스, 훅 테스트(.teamai/hooks/tests/)는 넣지 않는다.
set -eu

if [ $# -lt 1 ]; then
  echo "사용법: bash scripts/package-kit.sh <출력_디렉터리>" >&2
  exit 2
fi

REPO="$(cd "$(dirname "$0")/.." && pwd -P)"
OUT_DIR="$1"
mkdir -p "$OUT_DIR"
OUT_DIR="$(cd "$OUT_DIR" && pwd -P)"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
STAGE="$TMP/stage"
mkdir -p "$STAGE"

git -C "$REPO" ls-files -z -- \
  '.teamai/hooks/*.sh' \
  '.teamai/hooks/*.py' \
  '.teamai/githooks/*' \
  .teamai/setup.sh \
  .teamai/run.sh \
  .teamai/VERSION \
  .teamai/rules.json \
  .claude/settings.json \
  .claude/commands/teamai-summary-model.md \
  .claude/commands/teamai-summary-frequency.md \
  .claude/commands/teamai-summary-off.md \
  .claude/commands/teamai-summary-on.md \
  .codex/hooks.json \
  .agents/hooks.json \
  scripts/install-kit.sh \
  ':(exclude).teamai/hooks/tests/**' \
  > "$TMP/tracked"

while IFS= read -r -d '' rel; do
  src="$REPO/$rel"
  [ -f "$src" ] && [ ! -L "$src" ] || continue
  mkdir -p "$STAGE/$(dirname "$rel")"
  cp -p "$src" "$STAGE/$rel"
done < "$TMP/tracked"

# macOS에서 묶으면 확장 속성이 ._파일과 LIBARCHIVE.xattr 머리말로 함께 들어간다(GNU tar가 경고를 낸다) → 빼고 묶는다.
COPYFILE_DISABLE=1 tar -czf "$OUT_DIR/teamai-kit.tar.gz" --no-xattrs -C "$STAGE" . 2>/dev/null \
  || COPYFILE_DISABLE=1 tar -czf "$OUT_DIR/teamai-kit.tar.gz" -C "$STAGE" .

(
  cd "$OUT_DIR"
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 teamai-kit.tar.gz > teamai-kit.tar.gz.sha256
  elif command -v sha256sum >/dev/null 2>&1; then
    sha256sum teamai-kit.tar.gz > teamai-kit.tar.gz.sha256
  else
    python3 -c 'import hashlib; h=hashlib.sha256(open("teamai-kit.tar.gz","rb").read()).hexdigest(); open("teamai-kit.tar.gz.sha256","w").write(f"{h}  teamai-kit.tar.gz\n")'
  fi
)

PUBLIC_URL="${TEAMAI_PUBLIC_URL:-}"
PUBLIC_URL="${PUBLIC_URL%/}"
python3 - "$REPO/scripts/remote-install-kit.sh" "$OUT_DIR/install-kit.sh" "$PUBLIC_URL" <<'PY'
import sys
src, dst, url = sys.argv[1:4]
text = open(src, encoding="utf-8").read()
text = text.replace("__TEAMAI_DEFAULT_SERVER__", url, 1)
open(dst, "w", encoding="utf-8").write(text)
PY
chmod +x "$OUT_DIR/install-kit.sh"
