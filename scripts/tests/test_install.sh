#!/usr/bin/env bash
# 쉬운 설치 시험: scripts/install-kit.sh(팀장)와 .teamai/setup.sh(팀원)
#   bash scripts/tests/test_install.sh
set -u
KIT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="$(mktemp -d)"
SERVER_PID=""
cleanup() {
  if [ -n "$SERVER_PID" ]; then kill "$SERVER_PID" 2>/dev/null; wait "$SERVER_PID" 2>/dev/null; fi
  rm -rf "$WORK"
}
trap cleanup EXIT
PASS=0
FAIL=0
ok() { PASS=$((PASS + 1)); }
bad() { FAIL=$((FAIL + 1)); echo "FAIL: $1"; }
check() { if eval "$2"; then ok; else bad "$1"; fi; }

new_repo() {
  d="$WORK/$1"
  mkdir -p "$d"
  git -C "$d" init -q
  git -C "$d" config user.email t@example.com
  git -C "$d" config user.name tester
  echo "$d"
}
export TEAMAI_BACKUP_STAMP=T1

# ---- 1. 빈 저장소에 키트 넣기
R1="$(new_repo empty)"
OUT="$(bash "$KIT/scripts/install-kit.sh" "$R1" 2>&1)"
check "훅 복사" '[ -x "$R1/.teamai/hooks/send.sh" ] && [ -f "$R1/.teamai/hooks/lib.py" ]'
check "githooks 복사" '[ -x "$R1/.teamai/githooks/post-commit" ]'
check "setup.sh 복사" '[ -f "$R1/.teamai/setup.sh" ]'
check "run.sh 복사(실행 권한 포함)" '[ -x "$R1/.teamai/run.sh" ]'
check "규칙 예시 복사" '[ -f "$R1/.teamai/rules.json" ]'
check "시험 폴더는 안 복사" '[ ! -e "$R1/.teamai/hooks/tests" ]'
check "에이전트 설정" '[ -f "$R1/.claude/settings.json" ] && [ -f "$R1/.codex/hooks.json" ] && [ -f "$R1/.agents/hooks.json" ]'
check "키·local.json 안 복사" '[ ! -e "$R1/.teamai/key" ] && [ ! -e "$R1/.teamai/local.json" ]'
check "gitignore 키" 'grep -qxF ".teamai/key" "$R1/.gitignore" && grep -qxF ".teamai/local.json" "$R1/.gitignore"'
check "아웃박스 보조 파일 무시" 'git -C "$R1" check-ignore -q .teamai/outbox.jsonl.rejected && git -C "$R1" check-ignore -q .teamai/outbox.jsonl.write.lock && git -C "$R1" check-ignore -q .teamai/outbox.jsonl.tmp.fixture'
check "빈 저장소는 백업 없음" '[ ! -d "$R1/.teamai/backup-T1" ]'
check "커밋 안내" 'printf "%s" "$OUT" | grep -q "git add"'
check "커밋 안 함" '! git -C "$R1" rev-parse HEAD >/dev/null 2>&1'
check "claude 설정이 키트와 같음" 'python3 -c "import json,sys; sys.exit(0 if json.load(open(sys.argv[1]))==json.load(open(sys.argv[2])) else 1)" "$KIT/.claude/settings.json" "$R1/.claude/settings.json"'

# ---- 2. 두 번 돌려도 같음
SNAP1="$(cd "$R1" && find . -path ./.git -prune -o -type f -print | sort | xargs shasum)"
TEAMAI_BACKUP_STAMP=T2 bash "$KIT/scripts/install-kit.sh" "$R1" >/dev/null 2>&1
SNAP2="$(cd "$R1" && find . -path ./.git -prune -o -type f -print | sort | xargs shasum)"
check "두 번째 실행 결과 같음" '[ "$SNAP1" = "$SNAP2" ]'
check "두 번째 실행 백업 없음" '[ ! -d "$R1/.teamai/backup-T2" ]'

# ---- 3. 이미 설정이 있는 저장소: 합치기와 백업
R2="$(new_repo existing)"
mkdir -p "$R2/.claude" "$R2/.teamai/hooks" "$R2/.agents"
cat > "$R2/.claude/settings.json" <<'EOF'
{"permissions":{"allow":["Bash(npm test)"]},"hooks":{"PreToolUse":[{"matcher":"Bash","hooks":[{"type":"command","command":"./mine.sh"}]}],"Notification":[{"hooks":[{"type":"command","command":"say hi"}]}]}}
EOF
echo '{"other":{"Stop":[]}}' > "$R2/.agents/hooks.json"
echo "old" > "$R2/.teamai/hooks/send.sh"
echo '{"team":"rules"}' > "$R2/.teamai/rules.json"
printf 'node_modules/' > "$R2/.gitignore"
bash "$KIT/scripts/install-kit.sh" "$R2" >/dev/null 2>&1
S="$R2/.claude/settings.json"
check "팀 권한 유지" 'grep -q "npm test" "$S"'
check "팀 훅 유지" 'grep -q "./mine.sh" "$S" && grep -q "say hi" "$S"'
check "team-ai 훅 추가" 'grep -q "block-dangerous-git.sh" "$S" && grep -q "send.sh Stop" "$S"'
check "agents 다른 묶음 유지" 'grep -q "\"other\"" "$R2/.agents/hooks.json" && grep -q "\"team-ai\"" "$R2/.agents/hooks.json"'
check "백업: settings" 'grep -q "./mine.sh" "$R2/.teamai/backup-T1/.claude/settings.json" && ! grep -q "send.sh" "$R2/.teamai/backup-T1/.claude/settings.json"'
check "백업: 덮어쓴 훅" '[ "$(cat "$R2/.teamai/backup-T1/.teamai/hooks/send.sh")" = "old" ]'
check "새 훅으로 바뀜" 'cmp -s "$KIT/.teamai/hooks/send.sh" "$R2/.teamai/hooks/send.sh"'
check "팀 규칙 유지" 'grep -q "\"team\"" "$R2/.teamai/rules.json"'
check "gitignore 기존 줄 유지" 'grep -qxF "node_modules/" "$R2/.gitignore" && grep -qxF ".teamai/key" "$R2/.gitignore"'
check "백업 폴더 무시" 'git -C "$R2" check-ignore -q .teamai/backup-T1/x'
SNAPA="$(shasum "$S")"
TEAMAI_BACKUP_STAMP=T3 bash "$KIT/scripts/install-kit.sh" "$R2" >/dev/null 2>&1
check "합친 뒤 다시 돌려도 같음" '[ "$SNAPA" = "$(shasum "$S")" ] && [ ! -d "$R2/.teamai/backup-T3" ]'
check "team-ai 훅 중복 없음" '[ "$(grep -c "block-dangerous-git.sh" "$S")" = 1 ]'

# ---- 4. 팀원 설정
FAKEBIN="$WORK/bin"
mkdir -p "$FAKEBIN"
printf '#!/bin/sh\nexit 0\n' > "$FAKEBIN/codex"
chmod +x "$FAKEBIN/codex"
KEY="tai_m_SECRETKEYVALUE1234567890abcdWXYZ"
echo '{"sharePrompts": true, "summary": false, "serverUrl": "http://old"}' > "$R1/.teamai/local.json"
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$FAKEBIN" TEAMAI_PLUGIN_URL="https://example.com/team-ai.zip" bash .teamai/setup.sh --server http://127.0.0.1:9 --web http://127.0.0.1:9/web --key "$KEY" 2>&1)"
check "키 저장" '[ "$(cat "$R1/.teamai/key")" = "$KEY" ]'
check "키 권한 600" '[ "$(stat -f %Lp "$R1/.teamai/key" 2>/dev/null || stat -c %a "$R1/.teamai/key")" = 600 ]'
check "키 원문 출력 안 함" '! printf "%s" "$OUT" | grep -q "SECRETKEYVALUE"'
check "키 끝 4글자 출력" 'printf "%s" "$OUT" | grep -q "…WXYZ"'
check "local.json 주소" 'python3 -c "import json,sys; c=json.load(open(sys.argv[1])); sys.exit(0 if c[\"serverUrl\"]==\"http://127.0.0.1:9\" and c[\"webUrl\"]==\"http://127.0.0.1:9/web\" else 1)" "$R1/.teamai/local.json"'
check "local.json 기존 값 유지" 'python3 -c "import json,sys; c=json.load(open(sys.argv[1])); sys.exit(0 if c[\"sharePrompts\"] is True and c[\"summary\"] is False else 1)" "$R1/.teamai/local.json"'
check "git 훅 켜짐" '[ "$(git -C "$R1" config core.hooksPath)" = ".teamai/githooks" ]'
check "codex 안내" 'printf "%s" "$OUT" | grep -q "/hooks에서"'
check "없는 claude 안내 안 함" '! printf "%s" "$OUT" | grep -q "Claude Code:"'
check "연결 실패 안내" 'printf "%s" "$OUT" | grep -q "서버에 연결하지 못했어요"'
check "연결 실패해도 설정 남음" '[ -f "$R1/.teamai/key" ] && [ -f "$R1/.teamai/local.json" ]'
check "확장 받는 곳" 'printf "%s" "$OUT" | grep -q "https://example.com/team-ai.zip"'
check "TEAMAI_PLUGIN_URL이 서버 주소보다 먼저" '! printf "%s" "$OUT" | grep -q "127.0.0.1:9/downloads/"'
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$FAKEBIN" bash .teamai/setup.sh --server http://127.0.0.1:9/ --key "$KEY" 2>&1)"
check "서버 내려받기 주소" 'printf "%s" "$OUT" | grep -q "받는 곳: http://127.0.0.1:9/downloads/team-ai-intellij-latest.zip$"'
check "체크섬 주소" 'printf "%s" "$OUT" | grep -q "http://127.0.0.1:9/downloads/team-ai-intellij-latest.zip.sha256"'
check "curl 받기 명령" 'printf "%s" "$OUT" | grep -q "curl -fLO http://127.0.0.1:9/downloads/team-ai-intellij-latest.zip"'
check "체크섬 확인 명령" 'printf "%s" "$OUT" | grep -q "shasum -a 256 -c team-ai-intellij-latest.zip.sha256"'
check "팀장에게 받기 안내 안 함" '! printf "%s" "$OUT" | grep -q "팀장에게"'
python3 -c "import json,sys; p=sys.argv[1]; c=json.load(open(p)); c['pluginUrl']='https://files.example.com/p.zip'; json.dump(c, open(p,'w'))" "$R1/.teamai/local.json"
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$FAKEBIN" bash .teamai/setup.sh --server http://127.0.0.1:9 --key "$KEY" 2>&1)"
check "local.json pluginUrl이 먼저" 'printf "%s" "$OUT" | grep -q "받는 곳: https://files.example.com/p.zip" && ! printf "%s" "$OUT" | grep -q "/downloads/"'
python3 -c "import json,sys; p=sys.argv[1]; c=json.load(open(p)); c.pop('pluginUrl'); json.dump(c, open(p,'w'))" "$R1/.teamai/local.json"

# ---- 5. 에이전트가 없을 때, --key 없이(묻기), 다시 돌리기
mkdir -p "$WORK/nobin"
OUT="$(cd "$R1" && printf '\n' | TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh 2>&1)"
check "에이전트 없음 안내" 'printf "%s" "$OUT" | grep -q "IntelliJ 확장은 선택 사항이에요"'
check "키 물어봄" 'printf "%s" "$OUT" | grep -q "개인 키를 붙여 넣어 주세요"'
check "Enter면 기존 키 유지" '[ "$(cat "$R1/.teamai/key")" = "$KEY" ]'
check "다시 돌려도 주소 유지" 'grep -q "127.0.0.1:9/web" "$R1/.teamai/local.json"'
check "물을 때도 키 원문 없음" '! printf "%s" "$OUT" | grep -q "SECRETKEYVALUE"'
NEWKEY="tai_m_ANOTHERKEY000000000000000000QRST"
OUT="$(cd "$R1" && printf '%s\n' "$NEWKEY" | TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh 2>&1)"
check "물어서 받은 키 저장" '[ "$(cat "$R1/.teamai/key")" = "$NEWKEY" ] && ! printf "%s" "$OUT" | grep -q "ANOTHERKEY"'
R3="$(new_repo nokey)"
bash "$KIT/scripts/install-kit.sh" "$R3" >/dev/null 2>&1
OUT="$(cd "$R3" && printf '\n' | TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh 2>&1)"
check "키가 없으면 멈춤" '[ ! -e "$R3/.teamai/key" ] && printf "%s" "$OUT" | grep -q "개인 키가 없어요"'

# ---- 6. 서버 연결 성공(가짜 서버, 임의 포트)
PORTFILE="$WORK/port"
python3 - "$PORTFILE" <<'PY' &
import http.server, json, sys
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        good = self.path == "/api/me" and self.headers.get("Authorization") == "Bearer tai_m_ANOTHERKEY000000000000000000QRST"
        self.send_response(200 if good else 401)
        self.end_headers()
        self.wfile.write(b'{"latestKitVersion":"2026.12.11.1"}' if good else b"{}")
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        event = json.loads(body)
        good = self.path == "/v1/events" and event["event"] == "SetupCheck" and event["sessionId"] == "setup-check" and set(event) == {"eventId", "event", "sessionId", "occurredAt", "kitVersion"} and self.headers.get("Authorization") == "Bearer tai_m_ANOTHERKEY000000000000000000QRST"
        self.send_response(202 if good else 400)
        self.end_headers()
    def log_message(self, *a):
        pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
open(sys.argv[1], "w").write(str(s.server_address[1]))
s.serve_forever()
PY
SERVER_PID=$!
i=0
while [ ! -s "$PORTFILE" ] && [ $i -lt 50 ]; do sleep 0.1; i=$((i + 1)); done
PORT="$(cat "$PORTFILE")"
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server "http://127.0.0.1:$PORT" --key "$NEWKEY" 2>&1)"
check "연결 성공 안내" 'printf "%s" "$OUT" | grep -q "서버 연결 확인"'
OUT="$(cd "$R1" && TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server "http://127.0.0.1:$PORT" --key tai_m_WRONG0000 2>&1)"
check "키 틀림 안내" 'printf "%s" "$OUT" | grep -q "개인 키가 맞지 않아요"'

# ---- 7. Windows처럼 python3가 없거나 가짜인 환경(PATH에서 python을 빼고 가짜를 둔다)
REALPY="$(python3 -c 'import sys; print(sys.executable)')"
SYS="$WORK/sys"; mkdir -p "$SYS"
for d in /bin /usr/bin /usr/sbin /sbin; do
  [ -d "$d" ] || continue
  for f in "$d"/*; do
    n="${f##*/}"
    case "$n" in python*|py|pydoc*) continue ;; esac
    [ -e "$SYS/$n" ] || ln -s "$f" "$SYS/$n" 2>/dev/null
  done
done
mkbin() { mkdir -p "$WORK/$1"; printf '%s\n' "$3" > "$WORK/$1/$2"; chmod +x "$WORK/$1/$2"; }
mkbin store python3 '#!/bin/sh
echo "Python was not found; run without arguments to install from the Microsoft Store" >&2
exit 9009'
mkbin onlypython python "#!/bin/sh
exec \"$REALPY\" \"\$@\""
mkbin onlypy py "#!/bin/sh
[ \"\$1\" = \"-3\" ] || exit 1
shift
exec \"$REALPY\" \"\$@\""
mkbin py2 python '#!/bin/sh
exit 1'
pyof() { "$REALPY" -c "import json,sys; print(json.load(open(sys.argv[1])).get('python',''))" "$1"; }

W1="$(new_repo win1)"
bash "$KIT/scripts/install-kit.sh" "$W1" >/dev/null 2>&1
check "gitattributes eol=lf" 'grep -qxF ".teamai/hooks/*.sh text eol=lf" "$W1/.gitattributes"'
OUT="$(cd "$W1" && PATH="$WORK/onlypython:$SYS" TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key "$KEY" 2>&1)"
check "python3 없음 + python → 설정 끝까지" 'printf "%s" "$OUT" | grep -q "끝났어요" && [ "$(git -C "$W1" config core.hooksPath)" = ".teamai/githooks" ]'
check "찾은 python을 local.json에 저장" '[ "$(pyof "$W1/.teamai/local.json")" = "$WORK/onlypython/python" ]'

W2="$(new_repo win2)"
bash "$KIT/scripts/install-kit.sh" "$W2" >/dev/null 2>&1
OUT="$(cd "$W2" && PATH="$WORK/store:$WORK/onlypython:$SYS" TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key "$KEY" 2>&1)"
check "python3가 가짜 별칭 → python으로 설정" 'printf "%s" "$OUT" | grep -q "끝났어요" && [ "$(pyof "$W2/.teamai/local.json")" = "$WORK/onlypython/python" ]'

W3="$(new_repo win3)"
bash "$KIT/scripts/install-kit.sh" "$W3" >/dev/null 2>&1
OUT="$(cd "$W3" && PATH="$WORK/store:$WORK/py2:$WORK/onlypy:$SYS" TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key "$KEY" 2>&1)"
check "py -3만 있음 → 설정" 'printf "%s" "$OUT" | grep -q "끝났어요" && [ "$(pyof "$W3/.teamai/local.json")" = "$WORK/onlypy/py -3" ]'

W4="$(new_repo win4)"
bash "$KIT/scripts/install-kit.sh" "$W4" >/dev/null 2>&1
OUT="$(cd "$W4" && PATH="$WORK/store:$WORK/py2:$SYS" TEAMAI_FORCE_WINDOWS=1 TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key "$KEY" 2>&1)"; RC=$?
check "파이썬 없음 → 멈춤(종료 코드 3)" '[ "$RC" = 3 ] && printf "%s" "$OUT" | grep -q "필요한 도구가 없어 설정을 멈췄어요: python3"'
check "파이썬 없음 → Windows 설치 안내" 'printf "%s" "$OUT" | grep -q "python.org" && printf "%s" "$OUT" | grep -q "Add python.exe to PATH" && printf "%s" "$OUT" | grep -q "앱 실행 별칭" && printf "%s" "$OUT" | grep -q "Git Bash"'
check "파이썬 없음 → 아무것도 안 씀" '[ ! -e "$W4/.teamai/key" ] && [ ! -e "$W4/.teamai/local.json" ] && [ -z "$(git -C "$W4" config core.hooksPath)" ]'

W5="$(new_repo win5)"
bash "$KIT/scripts/install-kit.sh" "$W5" >/dev/null 2>&1
printf 'echo hi\r\n' >> "$W5/.teamai/hooks/send.sh"
OUT="$(cd "$W5" && TEAMAI_FORCE_WINDOWS=1 TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key "$KEY" 2>&1)"; RC=$?
check "CRLF 셸 파일 감지(Windows)" '[ "$RC" = 4 ] && printf "%s" "$OUT" | grep -q "CRLF" && printf "%s" "$OUT" | grep -q ".teamai/hooks/send.sh"'
OUT="$(cd "$W5" && bash .teamai/setup.sh --check 2>&1)"
check "--check도 CRLF 보여 줌" 'printf "%s" "$OUT" | grep -q "CRLF 셸 파일: .*send.sh"'

# 중간 실패는 어느 단계인지 보인다(local.json 자리에 폴더 → 쓰기 실패)
W6="$(new_repo win6)"
bash "$KIT/scripts/install-kit.sh" "$W6" >/dev/null 2>&1
mkdir -p "$W6/.teamai/local.json"
OUT="$(cd "$W6" && TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key "$KEY" 2>&1)"; RC=$?
check "중간 실패 → 단계 표시" '[ "$RC" != 0 ] && printf "%s" "$OUT" | grep -q "\"local.json 쓰기\" 단계에서 멈췄어요"'

# --check: 가짜 서버(성공), 키 끝 4글자만, CLAUDECODE, outbox 수, 시험 이벤트
(cd "$R1" && TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server "http://127.0.0.1:$PORT" --key "$NEWKEY" >/dev/null 2>&1)
printf '{"a":1}\n{"b":2}\n' > "$R1/.teamai/outbox.jsonl"
OUT="$(cd "$R1" && PATH="$WORK/store:$WORK/onlypython:$SYS" CLAUDECODE=1 bash .teamai/setup.sh --check 2>&1)"
check "--check 키 끝 4글자만" 'printf "%s" "$OUT" | grep -q "개인 키: …QRST" && ! printf "%s" "$OUT" | grep -q "ANOTHERKEY"'
check "--check 훅·파이썬·curl·주소" 'printf "%s" "$OUT" | grep -q "git 훅 경로: .teamai/githooks" && printf "%s" "$OUT" | grep -q "파이썬: " && printf "%s" "$OUT" | grep -q "curl: /" && printf "%s" "$OUT" | grep -q "서버 http://127.0.0.1:$PORT"'
check "--check 서버 연결·outbox·AI" 'printf "%s" "$OUT" | grep -q "서버 연결: 성공" && printf "%s" "$OUT" | grep -q "outbox 쌓인 이벤트: 2개" && printf "%s" "$OUT" | grep -q "AI 안에서 실행 중: 예"'
check "--check 시험 이벤트" 'printf "%s" "$OUT" | grep -q "시험 이벤트: 보냄(HTTP 202)"'
check "--check 키트 최신" 'printf "%s" "$OUT" | grep -q "키트: 최신이에요(2026.12.11.1)"'
# 키트 버전(ops/01): 이 저장소 키트가 서버가 아는 최신보다 낮으면 갱신 방법을 보여 준다.
check "VERSION 복사" '[ "$(cat "$R1/.teamai/VERSION")" = "$(cat "$KIT/.teamai/VERSION")" ]'
cp "$R1/.teamai/VERSION" "$WORK/version.bak"
printf '2026.11.01\n' > "$R1/.teamai/VERSION"
OUT="$(cd "$R1" && bash .teamai/setup.sh --check 2>&1)"
check "--check 옛 키트 안내" 'printf "%s" "$OUT" | grep -q "키트가 옛 버전이에요(이 저장소 2026.11.01, 최신 2026.12.11.1)" && printf "%s" "$OUT" | grep -q "갱신 방법: 팀 저장소 맨 위에서 git pull 뒤 bash .teamai/setup.sh"'
rm "$R1/.teamai/VERSION"
OUT="$(cd "$R1" && bash .teamai/setup.sh --check 2>&1)"
check "--check VERSION 없음도 옛 키트" 'printf "%s" "$OUT" | grep -q "키트가 옛 버전이에요(이 저장소 버전 없음"'
cp "$WORK/version.bak" "$R1/.teamai/VERSION"
OUT="$(cd "$W4" && PATH="$WORK/store:$WORK/py2:$SYS" bash .teamai/setup.sh --check 2>&1)"; RC=$?
check "--check 파이썬 없어도 진단" '[ "$RC" = 0 ] && printf "%s" "$OUT" | grep -q "파이썬: 없음" && printf "%s" "$OUT" | grep -q "개인 키: 없음"'

# ---- 8. --key-file (가짜 키만 쓴다)
K1="$(new_repo keyfile)"
bash "$KIT/scripts/install-kit.sh" "$K1" >/dev/null 2>&1
FKEY="tai_m_FAKEFILEKEY0000000000000000LMNO"
DL="$WORK/Downloads"; mkdir -p "$DL"
runk() { (cd "$K1" && TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 "$@" 2>&1 </dev/null); }
printf '%s\n' "$FKEY" > "$DL/teamai-key-tester.txt"
OUT="$(runk --key-file "$DL/teamai-key-tester.txt")"; RC=$?
check "키 파일 정상" '[ "$RC" = 0 ] && [ "$(cat "$K1/.teamai/key")" = "$FKEY" ]'
check "키 파일: 끝 4글자만" 'printf "%s" "$OUT" | grep -q "…LMNO" && ! printf "%s" "$OUT" | grep -q "FAKEFILEKEY"'
check "키 파일: 대화형 아니면 묻지 않고 안내" '! printf "%s" "$OUT" | grep -q "지울까요" && printf "%s" "$OUT" | grep -q "받은 키 파일을 지워 주세요" && [ -f "$DL/teamai-key-tester.txt" ]'
check "키 파일: --key 경고 없음" '! printf "%s" "$OUT" | grep -q "셸 기록에 남을 수"'
printf '  %s  \r\nsecond\r\n' "$FKEY" > "$DL/crlf.txt"
rm -f "$K1/.teamai/key"
OUT="$(runk --key-file "$DL/crlf.txt")"
check "키 파일: CRLF·앞뒤 공백" '[ "$(cat "$K1/.teamai/key")" = "$FKEY" ]'
printf '\xef\xbb\xbf%s' "$FKEY" > "$DL/bom.txt"
rm -f "$K1/.teamai/key"
OUT="$(runk --key-file "$DL/bom.txt")"
check "키 파일: BOM·줄바꿈 없음" '[ "$(cat "$K1/.teamai/key")" = "$FKEY" ]'
: > "$DL/empty.txt"
rm -f "$K1/.teamai/key"
OUT="$(runk --key-file "$DL/empty.txt")"; RC=$?
check "키 파일: 빈 파일 멈춤" '[ "$RC" = 2 ] && printf "%s" "$OUT" | grep -q "키 파일이 비어 있어요" && [ ! -e "$K1/.teamai/key" ]'
OUT="$(runk --key-file "$DL/nothere.txt")"; RC=$?
check "키 파일: 없는 파일 멈춤" '[ "$RC" = 2 ] && printf "%s" "$OUT" | grep -q "키 파일을 찾지 못했어요" && [ ! -e "$K1/.teamai/key" ]'
printf 'hello world\n' > "$DL/bad.txt"
OUT="$(runk --key-file "$DL/bad.txt")"; RC=$?
check "키 파일: 모양 틀림 멈춤" '[ "$RC" = 2 ] && printf "%s" "$OUT" | grep -q "개인 키(tai_m_로 시작) 모양이 아니에요" && [ ! -e "$K1/.teamai/key" ]'
printf 'tai_t_FAKETEAMKEY000000000000ABCD\n' > "$DL/team.txt"
OUT="$(runk --key-file "$DL/team.txt")"; RC=$?
check "키 파일: 팀 키 거절" '[ "$RC" = 2 ] && printf "%s" "$OUT" | grep -q "팀 키" && ! printf "%s" "$OUT" | grep -q "FAKETEAMKEY"'
printf 'tai_m_ab$cd!efgh\n' > "$DL/odd.txt"
OUT="$(runk --key-file "$DL/odd.txt")"; RC=$?
check "키 파일: 이상한 글자 멈춤" '[ "$RC" = 2 ] && printf "%s" "$OUT" | grep -q "개인 키 모양이 아니에요"'
printf '%s\n' "$FKEY" > "$DL/teamai-key-김승호.txt"
rm -f "$K1/.teamai/key"
OUT="$(runk --key-file "$DL/teamai-key-김승호.txt")"; RC=$?
check "키 파일: 한글 파일 이름" '[ "$RC" = 0 ] && [ "$(cat "$K1/.teamai/key")" = "$FKEY" ]'
HOMEK="$WORK/home"; mkdir -p "$HOMEK/Downloads"
printf '%s\n' "$FKEY" > "$HOMEK/Downloads/teamai-key-t.txt"
rm -f "$K1/.teamai/key"
OUT="$(cd "$K1" && HOME="$HOMEK" TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key-file '~/Downloads/teamai-key-t.txt' 2>&1 </dev/null)"
check "키 파일: ~ 경로" '[ "$(cat "$K1/.teamai/key")" = "$FKEY" ]'
DRIVE="$WORK/drive"; mkdir -p "$DRIVE/c/Users/승호/Downloads"
printf '%s\r\n' "$FKEY" > "$DRIVE/c/Users/승호/Downloads/teamai-key-승호.txt"
rm -f "$K1/.teamai/key"
OUT="$(cd "$K1" && TEAMAI_DRIVE_ROOT="$DRIVE" TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key-file '/c/Users/승호/Downloads/teamai-key-승호.txt' 2>&1 </dev/null)"
check "키 파일: /c/Users 경로" '[ "$(cat "$K1/.teamai/key")" = "$FKEY" ]'
rm -f "$K1/.teamai/key"
OUT="$(cd "$K1" && TEAMAI_DRIVE_ROOT="$DRIVE" TEAMAI_AGENTS_PATH="$WORK/nobin" bash .teamai/setup.sh --server http://127.0.0.1:9 --key-file 'C:\Users\승호\Downloads\teamai-key-승호.txt' 2>&1 </dev/null)"
check "키 파일: C:\\Users 경로" '[ "$(cat "$K1/.teamai/key")" = "$FKEY" ]'
OUT="$(runk --key-file "$DL/teamai-key-tester.txt" --delete-key-file)"; RC=$?
check "--delete-key-file 지움" '[ "$RC" = 0 ] && [ ! -e "$DL/teamai-key-tester.txt" ] && printf "%s" "$OUT" | grep -q "받은 키 파일을 지웠어요"'
OUT="$(runk --key "$FKEY")"
check "--key 경고" 'printf "%s" "$OUT" | grep -q "셸 기록에 남을 수 있어요. --key-file을 권해요"'
OUT="$(runk --key "$FKEY" --key-file "$DL/crlf.txt")"; RC=$?
check "--key·--key-file 같이 쓰면 멈춤" '[ "$RC" = 2 ]'

# ---- 9. 원격 한 줄 설치(package-kit.sh + HTTP /downloads/ + install-kit.sh)
PKG_OUT="$WORK/downloads"
mkdir -p "$PKG_OUT"
bash "$KIT/scripts/package-kit.sh" "$PKG_OUT"
check "패키징 출력 파일 3종" '[ -s "$PKG_OUT/teamai-kit.tar.gz" ] && [ -s "$PKG_OUT/teamai-kit.tar.gz.sha256" ] && [ -x "$PKG_OUT/install-kit.sh" ]'
check "패키징 체크섬 유효" '(cd "$PKG_OUT" && shasum -a 256 -c teamai-kit.tar.gz.sha256 >/dev/null)'
check "패키징에 테스트·로컬 비밀 없음" '! tar -tzf "$PKG_OUT/teamai-kit.tar.gz" | grep -qE "hooks/tests/|\\.teamai/key$|\\.teamai/local\\.json$|outbox"'
check "패키징에 run.sh 포함" 'tar -tzf "$PKG_OUT/teamai-kit.tar.gz" | grep -q "teamai/run.sh$"'

DL_PORTFILE="$WORK/dl_port"
python3 - "$PKG_OUT" "$DL_PORTFILE" <<'PY' &
import functools, http.server, os, sys
root, portfile = sys.argv[1:3]
class H(http.server.SimpleHTTPRequestHandler):
    def translate_path(self, path):
        rel = path.split("?", 1)[0].lstrip("/")
        if rel.startswith("downloads/"):
            rel = rel[len("downloads/"):]
        return os.path.join(root, rel)
    def log_message(self, *a):
        pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
open(portfile, "w").write(str(s.server_address[1]))
s.serve_forever()
PY
DL_PID=$!
i=0
while [ ! -s "$DL_PORTFILE" ] && [ $i -lt 50 ]; do sleep 0.1; i=$((i + 1)); done
DL_PORT="$(cat "$DL_PORTFILE")"

R_REMOTE="$(new_repo remote)"
OUT_REMOTE="$(cd "$R_REMOTE" && curl -fsSL "http://127.0.0.1:$DL_PORT/downloads/install-kit.sh" | bash -s -- --server "http://127.0.0.1:$DL_PORT" 2>&1)"
check "원격 한 줄 설치: 훅·setup.sh·설정" '[ -x "$R_REMOTE/.teamai/hooks/send.sh" ] && [ -f "$R_REMOTE/.teamai/setup.sh" ] && [ -f "$R_REMOTE/.claude/settings.json" ] && [ -f "$R_REMOTE/.codex/hooks.json" ] && [ -f "$R_REMOTE/.agents/hooks.json" ]'
check "원격 한 줄 설치: gitignore·커밋 안내" 'grep -qxF ".teamai/key" "$R_REMOTE/.gitignore" && printf "%s" "$OUT_REMOTE" | grep -q "git add"'

# TEAMAI_PUBLIC_URL을 주입하면 --server 없이도 동작한다.
TEAMAI_PUBLIC_URL="http://127.0.0.1:$DL_PORT" bash "$KIT/scripts/package-kit.sh" "$PKG_OUT"
R_DEFAULT="$(new_repo remote_default)"
(cd "$R_DEFAULT" && curl -fsSL "http://127.0.0.1:$DL_PORT/downloads/install-kit.sh" | bash >/dev/null 2>&1)
check "원격 한 줄 설치: DEFAULT_SERVER 주입" '[ -f "$R_DEFAULT/.teamai/VERSION" ] && [ -x "$R_DEFAULT/.teamai/hooks/send.sh" ]'

# 체크섬이 틀리면 즉시 중단하고 대상 저장소에 아무것도 쓰지 않는다.
printf 'corrupted\n' > "$PKG_OUT/teamai-kit.tar.gz"
R_BAD="$(new_repo remote_bad)"
(cd "$R_BAD" && curl -fsSL "http://127.0.0.1:$DL_PORT/downloads/install-kit.sh" | bash -s -- --server "http://127.0.0.1:$DL_PORT" >/dev/null 2>&1)
BAD_RC=$?
kill "$DL_PID" 2>/dev/null || true
wait "$DL_PID" 2>/dev/null || true
check "원격 한 줄 설치: 체크섬 불일치 시 중단" '[ "$BAD_RC" != 0 ] && [ ! -e "$R_BAD/.teamai" ] && [ ! -e "$R_BAD/.claude" ]'

echo "install: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
