#!/usr/bin/env bash
# 사람 작업 git 훅 시험: bash .teamai/hooks/tests/test_git_hooks.sh
# 임시 git 저장소에서 커밋·브랜치 이동·파일 checkout·서버 꺼짐·개인 키 없음·AI 세션 안·기존 훅 함께 실행을 본다.
set -u
unset CLAUDECODE TEAMAI_KEY TEAMAI_URL
SRC="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
FAIL=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; fi; }

# 받은 요청 본문을 한 줄씩 적는 가짜 서버(빈 포트를 고른다)
LOG="$TMP/requests.log"; : > "$LOG"
cat > "$TMP/server.py" <<'PY'
import http.server, sys
log = sys.argv[1]
class H(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode()
        with open(log, "a") as f:
            f.write(self.path + " " + body + "\n")
        self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers()
        self.wfile.write(b'{"accepted":1}')
    def log_message(self, *a): pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
print(s.server_port, flush=True)
s.serve_forever()
PY
python3 "$TMP/server.py" "$LOG" > "$TMP/port" &
SERVER_PID=$!
trap 'kill $SERVER_PID 2>/dev/null; rm -rf "$TMP"' EXIT
for _ in $(seq 50); do [ -s "$TMP/port" ] && break; sleep 0.1; done
PORT="$(cat "$TMP/port")"

new_repo() {
  local repo="$1"
  mkdir -p "$repo" && cd "$repo" && git init -q -b main && git config user.email t@example.com && git config user.name t
  mkdir -p .teamai && cp -R "$SRC/hooks" "$SRC/githooks" .teamai/
  printf '.teamai/key\n.teamai/local.json\n.teamai/outbox.jsonl\n.teamai/.outbox.lock/\n' > .gitignore
  echo base > a.txt && git add -A && git commit -qm base
}
export TEAMAI_GIT_HOOK_SYNC=1

# 1) 설치: 이미 쓰던 hooksPath는 덮어쓰지 않고 함께 돈다(기존 pre-commit의 실패가 그대로 커밋을 막는다).
R="$TMP/r1"; new_repo "$R"
mkdir -p my-hooks && printf '#!/bin/sh\necho ran >> "%s/prev.log"\n[ ! -f "%s/block" ]\n' "$R" "$R" > my-hooks/pre-commit \
  && cp my-hooks/pre-commit my-hooks/post-commit && chmod +x my-hooks/*
git config core.hooksPath my-hooks
bash .teamai/hooks/install-git-hooks.sh >/dev/null
check "설치 → core.hooksPath=.teamai/githooks, 이전 값 보존" \
  "$([ "$(git config core.hooksPath)" = .teamai/githooks ] && [ "$(git config teamai.previousHooksPath)" = my-hooks ] && echo 1)"
printf 'tai_m_test\n' > .teamai/key
printf '{"serverUrl":"http://127.0.0.1:%s"}' "$PORT" > .teamai/local.json

# 2) 커밋: 마지막 커밋 파일 + 작업 트리 파일을 HumanWork로 보낸다
echo x > b.txt && echo dirty > a.txt && git add b.txt && git commit -qm "add b"; RC=$?
check "커밋 성공 + 기존 pre-commit·post-commit도 실행" "$([ $RC = 0 ] && [ "$(grep -c ran prev.log)" = 2 ] && echo 1)"
LINE="$(grep '/v1/events ' "$LOG" | tail -1)"
check "커밋 → HumanWork(b.txt 커밋, a.txt 작업 트리)" "$(printf '%s' "${LINE#* }" | python3 -c '
import json,sys; p=json.load(sys.stdin); print(1 if p["event"]=="HumanWork" and {"a.txt","b.txt"} <= set(p["changedFiles"]) and not any(f.startswith(".teamai/key") for f in p["changedFiles"]) else 0)')"
HASH="$(git rev-parse --short HEAD)"
check "커밋 → 메시지 첫 줄·짧은 해시·브랜치·커밋 파일" "$(printf '%s' "${LINE#* }" | H="$HASH" python3 -c '
import json,os,sys; c=json.load(sys.stdin).get("commit") or {}; print(1 if c.get("message")=="add b" and c.get("hash")==os.environ["H"] and c.get("branch")=="main" and c.get("files")==["b.txt"] else 0)')"
echo s > s.txt && git add s.txt && git commit -qm "fix login token=abc123secretvalue ghp_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" -m "body line"
LINE="$(grep '/v1/events ' "$LOG" | tail -1)"
check "커밋 메시지 속 비밀 가림, 첫 줄만" "$(printf '%s' "${LINE#* }" | python3 -c '
import json,sys; m=json.load(sys.stdin)["commit"]["message"]; print(1 if "[REDACTED]" in m and "abc123secretvalue" not in m and "ghp_" not in m and "body" not in m else 0)')"

git checkout -q -b feat/notification-108-notification-domain-events
echo long > long.txt && git add long.txt && git commit -qm "add notification"
LINE="$(grep '/v1/events ' "$LOG" | tail -1)"
check "32자 이상 긴 브랜치 커밋도 [REDACTED] 없이 브랜치 유지" "$(printf '%s' "${LINE#* }" | python3 -c '
import json,sys; print(1 if json.load(sys.stdin)["commit"]["branch"]=="feat/notification-108-notification-domain-events" else 0)')"
git checkout -q main

touch block; echo y > c.txt && git add c.txt; git commit -qm blocked 2>/dev/null; RC=$?
check "기존 pre-commit 실패 → 커밋 막힘(종료 코드 유지)" "$([ $RC != 0 ] && echo 1)"; rm -f block; git reset -q c.txt; rm c.txt

# 3) 브랜치 이동은 보내고 파일 하나 checkout은 보내지 않는다
N="$(grep -c '/v1/events ' "$LOG")"
git checkout -q -b feature
check "브랜치 이동 → 보냄" "$([ "$(grep -c '/v1/events ' "$LOG")" = $((N + 1)) ] && echo 1)"
check "브랜치 이동 → commit 없음" "$(grep '/v1/events ' "$LOG" | tail -1 | grep -qv '"commit"' && echo 1)"
git checkout -q -- a.txt
check "파일 checkout → 보내지 않음" "$([ "$(grep -c '/v1/events ' "$LOG")" = $((N + 1)) ] && echo 1)"

# 4) AI 세션 안(CLAUDECODE)의 git 명령은 AI 훅이 보내므로 보내지 않는다
echo z > d.txt && git add d.txt && CLAUDECODE=1 git commit -qm ai
check "AI 세션 안 커밋 → 보내지 않음" "$([ "$(grep -c '/v1/events ' "$LOG")" = $((N + 1)) ] && echo 1)"

# 5) 서버 꺼짐: git은 바로 끝나고 outbox에 쌓인다
printf '{"serverUrl":"http://127.0.0.1:9"}' > .teamai/local.json
START=$(date +%s); echo w > e.txt && git add e.txt && git commit -qm down; RC=$?; END=$(date +%s)
check "서버 꺼짐 → 커밋 성공, 5초 안" "$([ $RC = 0 ] && [ $((END - START)) -lt 5 ] && echo 1)"
check "서버 꺼짐 → outbox에 HumanWork" "$(grep -q '"event":"HumanWork"' .teamai/outbox.jsonl && echo 1)"
printf '{"serverUrl":"http://127.0.0.1:%s"}' "$PORT" > .teamai/local.json
git checkout -q main
check "서버 복구 → outbox 재전송" "$(grep -q '/v1/events/batch .*HumanWork' "$LOG" && [ ! -s .teamai/outbox.jsonl ] && echo 1)"

# 6) 개인 키 없음: 조용히 끝나고 아무것도 보내거나 쌓지 않는다
R2="$TMP/r2"; new_repo "$R2"; bash .teamai/hooks/install-git-hooks.sh >/dev/null
printf '{"serverUrl":"http://127.0.0.1:%s"}' "$PORT" > .teamai/local.json
N="$(wc -l < "$LOG")"
OUT="$(echo k > k.txt && git add k.txt && git commit -qm nokey 2>&1)"; RC=$?
check "개인 키 없음 → 커밋 성공, 출력·전송·outbox 없음" \
  "$([ $RC = 0 ] && [ -z "$OUT" ] && [ "$(wc -l < "$LOG")" = "$N" ] && [ ! -e .teamai/outbox.jsonl ] && echo 1)"

# 7) 백그라운드 전송(기본값)도 git을 기다리게 하지 않는다
unset TEAMAI_GIT_HOOK_SYNC
cd "$R"; printf '{"serverUrl":"http://10.255.255.1:1"}' > .teamai/local.json
START=$(date +%s); echo v > f.txt && git add f.txt && git commit -qm bg; RC=$?; END=$(date +%s)
check "백그라운드 전송 → 응답 없는 서버여도 바로 끝남" "$([ $RC = 0 ] && [ $((END - START)) -lt 2 ] && echo 1)"

# 8) 머지 커밋(git merge develop)과 브랜치 이동은 다른 팀원이 머지한 파일을 내 바뀐 파일로 넣지 않는다
R3="$TMP/r3"; new_repo "$R3"
export TEAMAI_GIT_HOOK_SYNC=1
bash .teamai/hooks/install-git-hooks.sh >/dev/null
printf 'tai_m_test\n' > .teamai/key
printf '{"serverUrl":"http://127.0.0.1:%s"}' "$PORT" > .teamai/local.json
git checkout -q -b feat/auth
echo my_auth > auth.java && git add auth.java && git commit -qm "feat(auth) : 로그인 구현"
git checkout -q main
echo other_playlist > playlist.java && git add playlist.java && git commit -qm "feat(playlist) : 플레이리스트 구현"
git checkout -q feat/auth
# AI 세션 기준선 저장 후 main 머지
python3 -c 'import sys; sys.path.insert(0, ".teamai/hooks"); import lib; lib.save_git_baseline(".", "ai-merge-sess")'
echo my_edit > auth2.java && git add auth2.java && git commit -qm "feat(auth) : 필터 추가"
git merge --no-ff -q main -m "merge : develop 최신 내용 반영 [#43]"
LINE="$(grep '/v1/events ' "$LOG" | tail -1)"
check "post-merge → 남의 playlist.java 포함 안 함" "$(printf '%s' "${LINE#* }" | python3 -c '
import json,sys; p=json.load(sys.stdin); print(1 if "playlist.java" not in p.get("changedFiles", []) and "commit" not in p else 0)')"
check "AI 세션 git_committed_files → 내 auth2.java만 포함, 머지된 playlist.java 제외" "$(python3 -c '
import sys; sys.path.insert(0, ".teamai/hooks"); import lib
files = lib.compute_git_changed_files(".", "ai-merge-sess", cleanup=True)
print(1 if files == ["auth2.java"] else 0)')"
check "human_commit → 머지 커밋 HEAD는 None 반환" "$(python3 -c '
import sys; sys.path.insert(0, ".teamai/hooks"); import lib
print(1 if lib.human_commit(".") is None else 0)')"

# 9) 작업 전 경고·세션 끝 알림에서 직접 작업은 "팀원(직접 작업)"으로 보인다
printf '[{"cardId":null,"title":null,"memberName":"서준","fileScope":[],"changedFiles":["auth/Login.java"],"humanWork":true}]' \
  | python3 .teamai/hooks/lib.py save-watch "$R"
OUT="$(printf '{"session_id":"s1","tool_name":"Edit","tool_input":{"file_path":"%s/auth/Login.java"}}' "$R" \
  | CLAUDE_PROJECT_DIR="$R" bash .teamai/hooks/pre-edit.sh)"
check "작업 전 경고 → 서준(직접 작업)" "$(printf '%s' "$OUT" | grep -q '서준(직접 작업)' && echo 1)"
OUT="$(printf '[{"withMemberName":"서준","withCardTitle":null,"files":["auth/Login.java"],"humanWork":true}]' \
  | python3 .teamai/hooks/lib.py overlap-warning)"
check "세션 끝 알림 → 서준(직접 작업)" "$(printf '%s' "$OUT" | grep -q '서준(직접 작업)' && echo 1)"

[ "$FAIL" = 0 ] && echo "모두 통과" || exit 1
