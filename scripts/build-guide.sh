#!/usr/bin/env bash
# 설명서 원본(docs/guide)으로 묶음 MD와 PDF를 만든다. 배포 전에 이 컴퓨터에서 한 번 돌린다.
# 사용: bash scripts/build-guide.sh [출력 폴더(기본 build/guide)]
#   CHROME_BIN: Chrome·Chromium 실행 파일(없으면 흔한 위치에서 찾는다). 새 도구는 설치하지 않는다(ADR 0015).
#   TEAMAI_GUIDE_SKIP_PDF=1: MD만 만든다.
set -euo pipefail
repo="$(cd "$(dirname "$0")/.." && pwd -P)"
out="${1:-$repo/build/guide}"
mkdir -p "$out"
out="$(cd "$out" && pwd -P)"
guide="$repo/docs/guide"

python3 "$repo/scripts/guide_tool.py" check "$guide"

version="$(git -C "$repo" log -1 --format=%cs -- docs/guide 2>/dev/null || true)"
version="${version:-$(date +%Y-%m-%d)}"
python3 "$repo/scripts/guide_tool.py" bundle "$guide" "$out" "$version"
printf '%s\n' "$version" > "$out/VERSION"
echo "MD: $out/team-ai-guide.md (버전 $version)"

if [ "${TEAMAI_GUIDE_SKIP_PDF:-}" = 1 ]; then
  echo "PDF는 건너뜀(TEAMAI_GUIDE_SKIP_PDF=1)"
  exit 0
fi

chrome="${CHROME_BIN:-}"
if [ -z "$chrome" ]; then
  for c in "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" \
    "/Applications/Chromium.app/Contents/MacOS/Chromium" google-chrome google-chrome-stable chromium chromium-browser; do
    if [ -x "$c" ] || command -v "$c" > /dev/null 2>&1; then chrome="$c"; break; fi
  done
fi
if [ -z "$chrome" ]; then
  echo "Chrome·Chromium을 찾지 못했어요. CHROME_BIN=<경로>로 알려 주세요." >&2
  exit 1
fi

profile="$(mktemp -d)"
trap 'rm -rf "$profile"' EXIT
rm -f "$out/team-ai-guide.pdf"
"$chrome" --headless=new --disable-gpu --no-first-run --no-default-browser-check \
  --user-data-dir="$profile" --allow-file-access-from-files --no-pdf-header-footer \
  --print-to-pdf="$out/team-ai-guide.pdf" "file://$out/team-ai-guide.html" > "$out/chrome.log" 2>&1 || true
if [ ! -s "$out/team-ai-guide.pdf" ]; then
  echo "PDF를 만들지 못했어요. $out/chrome.log를 보세요." >&2
  exit 1
fi
rm -f "$out/chrome.log"
echo "PDF: $out/team-ai-guide.pdf"
