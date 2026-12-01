# git 안전장치

> AI가 되돌리기 어려운 git 명령을 실행하기 전에 막아요.

## 무엇을 하나

키트에 위험한 git 명령을 막는 훅이 기본으로 들어 있어요. AI가 아래 명령을 실행하려 하면 실행 **전에** 막고 이유를 알려 줘요.

- `git push`
- `git reset --hard`
- `git clean -f` / `--force`
- `git branch -D` (그리고 `-d`와 `-f`를 함께 쓴 것)
- `git checkout .`, `git restore .`

스테이징만 푸는 `git restore --staged .`와, git 명령이 아닌 일반 글자(예: `git status && echo push`)는 막지 않아요.

## 누구에게 좋은가

- **AI를 쓰는 팀원:** AI가 실수로 작업을 지우거나 원격에 밀어 올리는 일을 막아요.
- **AI를 안 쓰는 팀원:** 이 안전장치는 AI 안에서만 동작해요. 내가 터미널에서 직접 치는 git 명령은 막지 않아요.

## 어떻게 쓰나

1. 따로 켤 것은 없어요. Claude Code·Codex·Antigravity 모두 지원해요.
2. 꼭 필요한 명령이면 AI 바깥의 일반 터미널에서 직접 실행해요.
3. 끄려면 `.claude/settings.json`의 `hooks.PreToolUse`에서 `block-dangerous-git.sh` 항목을 지워요. 팀과 먼저 합의해요.

## 화면 캡처

_이 기능은 웹 화면이 없어요. AI 대화 창에 막힌 이유가 한국어로 보여요._
