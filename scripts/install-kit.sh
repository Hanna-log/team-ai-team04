#!/usr/bin/env bash
# 팀장용: team-ai 키트를 팀 저장소에 넣거나 새 키트로 갱신한다.
#   bash scripts/install-kit.sh <팀 저장소 경로>
# - 커밋할 파일(훅, 에이전트 설정, githooks, 팀원 설정 명령, 공용 규칙 예시)을 복사한다.
# - 키(.teamai/key)와 local.json은 복사하지 않고 .gitignore에 넣는다.
# - 내용이 다른 같은 파일이 있으면 덮어쓰기 전에 .teamai/backup-<시각>/에 백업한다.
# - .claude/settings.json, .codex/hooks.json, .agents/hooks.json은 합친다(팀이 쓰던 훅은 남기고 team-ai 훅만 바꾼다).
# - 다시 돌려도 안전하다. 커밋은 하지 않는다.
set -eu

KIT="$(cd "$(dirname "$0")/.." && pwd)"
if [ $# -lt 1 ]; then
  echo "사용법: bash scripts/install-kit.sh <팀 저장소 경로>" >&2
  exit 2
fi
if [ ! -d "$1" ]; then
  echo "팀 저장소 폴더가 없어요: $1" >&2
  exit 2
fi
DEST="$(cd "$1" && pwd)"
if ! git -C "$DEST" rev-parse --git-dir >/dev/null 2>&1; then
  echo "git 저장소가 아니에요: $DEST" >&2
  exit 2
fi
if [ "$DEST" = "$KIT" ]; then
  echo "키트 저장소 자신에는 넣지 않아요." >&2
  exit 2
fi

STAMP="${TEAMAI_BACKUP_STAMP:-$(date +%Y%m%d-%H%M%S)}"
BACKUP_DIR="$DEST/.teamai/backup-$STAMP"
CHANGED_LIST="$(mktemp)"
trap 'rm -f "$CHANGED_LIST"' EXIT

backup() { # $1 = 저장소 기준 경로
  if [ -f "$DEST/$1" ]; then
    mkdir -p "$BACKUP_DIR/$(dirname "$1")"
    cp -p "$DEST/$1" "$BACKUP_DIR/$1"
  fi
}

# 파일 하나 복사: 같으면 건너뛰고, 다르면 백업 후 덮어쓴다.
copy_file() { # $1 = 저장소 기준 경로
  src="$KIT/$1"
  dst="$DEST/$1"
  if [ -f "$dst" ] && cmp -s "$src" "$dst"; then
    return 0
  fi
  backup "$1"
  mkdir -p "$(dirname "$dst")"
  cp "$src" "$dst"
  if [ -x "$src" ]; then chmod +x "$dst"; fi
  echo "$1" >> "$CHANGED_LIST"
}

# 1) 훅 스크립트와 git 훅, 팀원 설정 명령
# .teamai/VERSION은 키트 버전(훅이 이벤트에 싣고, 서버가 옛 키트면 '키트 갱신 필요'를 보여 준다).
for f in "$KIT"/.teamai/hooks/*.sh "$KIT"/.teamai/hooks/*.py "$KIT"/.teamai/githooks/* "$KIT/.teamai/setup.sh" "$KIT/.teamai/run.sh" "$KIT/.teamai/VERSION"; do
  [ -f "$f" ] || continue
  copy_file "${f#"$KIT"/}"
done

# 1-1) Claude Code 슬래시 명령(대화 중 요약 모델·횟수 바꾸기, 이 세션 기록 끄기·켜기: /teamai-summary-model, /teamai-summary-frequency, /teamai-summary-off, /teamai-summary-on)
for f in "$KIT"/.claude/commands/teamai-*.md; do
  [ -f "$f" ] || continue
  copy_file "${f#"$KIT"/}"
done

# 2) 공용 규칙 예시: 팀이 이미 쓰는 규칙은 건드리지 않는다.
if [ ! -f "$DEST/.teamai/rules.json" ]; then
  copy_file ".teamai/rules.json"
fi

# 3) 에이전트 설정 합치기
merge_json() { # $1 = 경로, $2 = 방식(event|named)
  rel="$1"
  out="$(python3 - "$KIT/$rel" "$DEST/$rel" "$2" <<'PY'
import json, os, sys
kit_path, dest_path, mode = sys.argv[1:4]
kit = json.load(open(kit_path, encoding="utf-8"))
if os.path.isfile(dest_path):
    try:
        cur = json.load(open(dest_path, encoding="utf-8"))
    except Exception:
        sys.stderr.write("JSON으로 읽을 수 없어 백업 후 키트 내용으로 바꿔요: %s\n" % dest_path)
        cur = {}
    if not isinstance(cur, dict):
        cur = {}
else:
    cur = {}

def ours(entry):
    return ".teamai/hooks/" in json.dumps(entry, ensure_ascii=False)

if mode == "named":
    # .agents/hooks.json: 이름 붙은 묶음 단위. team-ai 묶음만 바꾼다.
    for name, block in kit.items():
        cur[name] = block
else:
    # .claude/settings.json, .codex/hooks.json: hooks.<이벤트> 목록에서 team-ai 항목만 바꾼다.
    hooks = cur.get("hooks")
    if not isinstance(hooks, dict):
        hooks = {}
    for event, entries in list(hooks.items()):
        if isinstance(entries, list):
            hooks[event] = [e for e in entries if not ours(e)]
    for event, entries in kit.get("hooks", {}).items():
        hooks.setdefault(event, [])
        hooks[event].extend(entries)
    for event in [k for k, v in hooks.items() if v == []]:
        del hooks[event]
    cur["hooks"] = hooks
print(json.dumps(cur, ensure_ascii=False, indent=2))
PY
)"
  if [ -f "$DEST/$rel" ] && [ "$(cat "$DEST/$rel")" = "$out" ]; then
    return 0
  fi
  backup "$rel"
  mkdir -p "$(dirname "$DEST/$rel")"
  printf '%s\n' "$out" > "$DEST/$rel"
  echo "$rel" >> "$CHANGED_LIST"
}
merge_json ".claude/settings.json" event
merge_json ".codex/hooks.json" event
merge_json ".agents/hooks.json" named

# 4) .gitignore: 키와 로컬 파일은 커밋하지 않는다.
IGNORES=".teamai/key
.teamai/local.json
.teamai/outbox.jsonl
.teamai/outbox.jsonl.*
.teamai/.outbox.lock/
.teamai/git-state/
.teamai/segments/
.teamai/summary.log
.teamai/overlap-watch.json
.teamai/models.json
.teamai/overlap-asked/
.teamai/rules-state.json
.teamai/arch-state/
.teamai/agy-prompt/
.teamai/agy-notice/
.teamai/backup-*/
.teamai/hooks/__pycache__/
.claude/settings.local.json"
GI="$DEST/.gitignore"
GI_TOUCHED=0
while IFS= read -r line; do
  if [ ! -f "$GI" ] || ! grep -qxF "$line" "$GI"; then
    if [ -s "$GI" ] && [ -n "$(tail -c1 "$GI")" ]; then printf '\n' >> "$GI"; fi
    printf '%s\n' "$line" >> "$GI"
    GI_TOUCHED=1
  fi
done <<EOF
$IGNORES
EOF
if [ "$GI_TOUCHED" = 1 ]; then echo ".gitignore" >> "$CHANGED_LIST"; fi

# 5) .gitattributes: Windows 팀원이 받아도 키트 셸 파일 줄 끝이 LF로 남게 한다.
ATTRS=".teamai/setup.sh text eol=lf
.teamai/run.sh text eol=lf
.teamai/hooks/*.sh text eol=lf
.teamai/hooks/*.py text eol=lf
.teamai/githooks/* text eol=lf"
GA="$DEST/.gitattributes"
GA_TOUCHED=0
while IFS= read -r line; do
  if [ ! -f "$GA" ] || ! grep -qxF "$line" "$GA"; then
    if [ -s "$GA" ] && [ -n "$(tail -c1 "$GA")" ]; then printf '\n' >> "$GA"; fi
    printf '%s\n' "$line" >> "$GA"
    GA_TOUCHED=1
  fi
done <<EOF
$ATTRS
EOF
if [ "$GA_TOUCHED" = 1 ]; then echo ".gitattributes" >> "$CHANGED_LIST"; fi

echo "team-ai 키트를 넣었어요: $DEST"
if [ -s "$CHANGED_LIST" ]; then
  echo "바뀐 파일:"
  sed 's/^/  - /' "$CHANGED_LIST"
else
  echo "키트 파일은 이미 최신이에요."
fi
if [ -d "$BACKUP_DIR" ]; then
  echo "덮어쓰기 전 파일은 .teamai/backup-$STAMP/에 백업했어요(커밋하지 않아요)."
fi
echo
echo "커밋할 것 (스크립트는 커밋하지 않아요):"
echo "  git add .teamai/hooks .teamai/githooks .teamai/setup.sh .teamai/run.sh .teamai/VERSION .teamai/rules.json .claude/settings.json .claude/commands/teamai-summary-model.md .claude/commands/teamai-summary-frequency.md .claude/commands/teamai-summary-off.md .claude/commands/teamai-summary-on.md .codex/hooks.json .agents/hooks.json .gitignore .gitattributes"
echo "  git commit -m \"chore: team-ai 키트 넣기\""
echo
echo "팀원에게: 웹 팀·키 관리에서 키를 발급하면 나오는 명령을 저장소 맨 위에서 실행하게 하세요."
echo "  bash .teamai/setup.sh --server <서버 주소> --web <웹 주소> --key <개인 키>"
