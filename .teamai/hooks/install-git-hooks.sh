#!/usr/bin/env bash
# 팀원별 한 번 설정: 이 저장소의 git 훅 경로를 .teamai/githooks로 돌린다.
# 이미 다른 core.hooksPath를 쓰고 있었다면 teamai.previousHooksPath에 적어 두고 함께 돌린다(덮어쓰지 않음).
# 되돌리기: git config --unset core.hooksPath (이전 값이 있었다면 git config core.hooksPath "$(git config teamai.previousHooksPath)")
set -eu
ROOT="$(git rev-parse --show-toplevel)"
cd "$ROOT"
CURRENT="$(git config --get core.hooksPath || true)"
if [ -n "$CURRENT" ] && [ "$CURRENT" != ".teamai/githooks" ]; then
  git config teamai.previousHooksPath "$CURRENT"
  echo "기존 core.hooksPath($CURRENT)를 teamai.previousHooksPath에 적어 두고 함께 실행해요."
fi
git config core.hooksPath .teamai/githooks
echo "team-ai git 훅을 설치했어요(core.hooksPath=.teamai/githooks). 커밋·브랜치 이동·pull 때 직접 작업한 파일을 보내요."
