#!/usr/bin/env bash
# 설명서 점검(네 칸·캡처·링크), MD 묶기, PDF 만들기를 임시 폴더에서 시험한다.
# Chrome이 없는 컴퓨터에서는 PDF 시험만 건너뛴다.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd -P)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0
check() { if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; fail=1; fi; }

check "실제 설명서 점검 통과" "python3 '$repo/scripts/guide_tool.py' check '$repo/docs/guide' > '$tmp/check.out'"

# 일부러 망가뜨린 사본: 칸 빠짐, 없는 캡처, 깨진 링크, 키처럼 보이는 값
bad="$tmp/bad/docs/guide"
mkdir -p "$tmp/bad/docs"
cp -R "$repo/docs/guide" "$bad"
cp -R "$repo/docs/design" "$tmp/bad/docs/design"
printf '# 망가진 문서\n\n## 무엇을 하나\n\n![없음](../../design/screenshots/none.png)\n\n[없는 곳](99-nowhere.md) tai_m_abcdef123456\n' > "$bad/features/99-broken.md"
python3 "$repo/scripts/guide_tool.py" check "$bad" > "$tmp/bad.out" || true
check "칸이 빠지면 실패" "grep -q '99-broken.md: 칸 순서' '$tmp/bad.out'"
check "캡처가 없으면 실패" "grep -q '캡처 없음' '$tmp/bad.out'"
check "깨진 링크면 실패" "grep -q '깨진 링크 99-nowhere.md' '$tmp/bad.out'"
check "키처럼 보이는 값이면 실패" "grep -q '실제 키처럼' '$tmp/bad.out'"

TEAMAI_GUIDE_SKIP_PDF=1 bash "$repo/scripts/build-guide.sh" "$tmp/out" > "$tmp/build.out" 2>&1
md="$tmp/out/team-ai-guide.md"
check "묶음 MD가 생김" "[ -s '$md' ]"
check "모든 기능 문서가 묶임" "[ \"\$(grep -c '^### 무엇을 하나' '$md')\" = \"\$(ls '$repo/docs/guide/features' | grep -c '\\.md$')\" ]"
check "문제 해결이 묶임" "grep -q '^## 문제 해결' '$md'"
check "문서 사이 링크는 앵커로 바뀜" "grep -q '](#troubleshooting)' '$md' && ! grep -q '\\.md)' '$md'"
check "그림 링크는 안내 글로 바뀜" "! grep -q '](\\.\\./' '$md'"
check "인쇄용 HTML에 스크립트 없음" "! grep -qi '<script' '$tmp/out/team-ai-guide.html'"

chrome=""
for c in "${CHROME_BIN:-}" "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" google-chrome chromium; do
  if [ -n "$c" ] && { [ -x "$c" ] || command -v "$c" > /dev/null 2>&1; }; then chrome="$c"; break; fi
done
if [ -n "$chrome" ]; then
  CHROME_BIN="$chrome" bash "$repo/scripts/build-guide.sh" "$tmp/pdf" > "$tmp/pdf.out" 2>&1 || cat "$tmp/pdf.out"
  check "PDF가 생기고 비어 있지 않음" "[ -s '$tmp/pdf/team-ai-guide.pdf' ] && head -c 5 '$tmp/pdf/team-ai-guide.pdf' | grep -q '%PDF-'"
else
  echo "skip PDF 시험(Chrome 없음)"
fi

exit "$fail"
