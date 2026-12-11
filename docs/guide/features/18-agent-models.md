# AI별 요약 모델

> 세션 요약을 쓸 모델을 AI별로 고르고, 비워 두면 가벼운 기본 모델로 요약해요.

> **이 포크에서는 다르게 동작해요.** 작업 모델은 team-ai가 건드리지 않아요. 각자 쓰던 모델 그대로이고, 대화 중 `/model`로 바꿔도 그대로 유지돼요. 웹 카드 이름도 **AI별 요약 모델**이고, 노력치 칸은 없어요(요약은 노력치를 쓰지 않아요).
>
> **요약 모델 기본값:** Claude Code `haiku`, Codex `gpt-6-luna`(노력치 low), Antigravity `gemini-4-hydrogen-low`. 계정에 그 모델이 없으면 아래 두 방법 중 하나로 바꿔요.
>
> - 웹: 개인 키로 접속해 **설정 → 팀·키 관리 → AI별 요약 모델**에서 골라 저장해요.
> - 대화 중: Claude Code는 `/teamai-summary-model sonnet`(지금 값 보기는 `/teamai-summary-model`, 되돌리기는 `/teamai-summary-model default`), 어느 AI든 `bash .teamai/hooks/summary-model.sh [claude|codex|agy] <모델|default>`.
>
> 두 곳은 서로 맞춰져요. 웹에서 바꾸면 다음 기록 때 내 컴퓨터로 받아 오고, 대화 중에 바꾸면 바로 웹에도 올려요(서버에 못 닿으면 다음 기록 때 올려요). 어디서 바꾸든 **마지막에 바꾼 값**을 써요. 웹 목록에 없는 모델을 명령으로 고르면 내 컴퓨터에만 저장돼요. 값은 `.teamai/local.json`의 `summaryModels`에 저장되고(커밋 안 됨) 다음 요약부터 적용돼요.
>
> **요약 횟수:** 같은 카드의 **요약 횟수**에서 **답변이 끝날 때마다**(기본), **줄이기**(30분마다·브랜치를 바꿀 때·세션 끝, Antigravity는 10분마다), **최소**(1시간마다·브랜치를 바꿀 때·세션 끝, Antigravity는 30분마다) 중에 골라요. 대화 중에는 `/teamai-summary-frequency every|reduced|minimal`(Codex·Antigravity는 `bash .teamai/hooks/summary-frequency.sh 값`)로도 바꿔요. 모델처럼 웹과 명령 중 마지막에 바꾼 값을 쓰고, `.teamai/local.json`의 `summaryFrequency`에 저장돼요. 자세한 표는 [팀 기록](03-team-records.md)에 있어요. `TEAMAI_SUMMARY_INTERVAL`(초) 환경 변수가 있으면 그 값이 먼저예요.
>
> 아래 본문은 원래 team-ai의 작업 모델 설명이에요.

## 무엇을 하나

개인 키로 접속한 팀원이 **설정 → 팀·키 관리**의 **AI별 작업 모델** 카드에서 Claude Code·Codex·Antigravity별로 쓸 모델과 노력치를 드롭다운으로 골라요. 고른 값은 이 프로젝트 설정에만 들어가고, 내 컴퓨터 전체 설정(`~/.claude`, `~/.codex`, `~/.gemini`)은 바꾸지 않아요.

| AI | 적용 범위 | 들어가는 곳 (이 프로젝트만) | 요약 옵션 |
| --- | --- | --- | --- |
| Claude Code | 작업 + 요약 | `.claude/settings.local.json`의 `model`·`effortLevel`, `run.sh` 실행 옵션 | `claude -p --model --effort` |
| Codex | 작업 + 요약 | `.codex/config.toml` 맨 위 `model`·`model_reasoning_effort`, `run.sh` 실행 옵션 | `codex exec -m -c model_reasoning_effort=…` |
| Antigravity | 명령으로 시작하면 작업에도, 그 밖은 요약만 | 설정 파일 안 씀(`bash .teamai/run.sh agy`로 시작할 때만 작업 모델 적용) | `agy -p --model` (`--effort` 없음) |

- **선택지는 서버 고정 목록이에요.** 목록에 없는 값은 저장되지 않아요(`400`). 새 모델은 서버를 갱신한 뒤에 고를 수 있고, Codex·Antigravity 목록은 계정이나 CLI 버전에 따라 다를 수 있어요.

| AI | 고를 수 있는 모델 | 노력치 |
| --- | --- | --- |
| Claude Code | 별칭 `sonnet`, `opus`, `haiku`, `fable`, `best`, `opusplan`, `sonnet[1m]`, `opus[1m]` / 전체 ID `claude-opus-5-5`, `claude-fable-5-2` | `low`, `medium`, `high`, `xhigh` |
| Codex | `gpt-6.2-sol`, `gpt-6.2-astra`, `gpt-6.1-terra`, `gpt-6.1-sol`, `gpt-6-astra`, `gpt-6-sol`, `gpt-6-luna`, `gpt-5.6-luna` | `low`, `medium`, `high`, `xhigh`, `max`, `ultra` (`gpt-6-luna`·`gpt-5.6-luna`는 `ultra` 없음) |
| Antigravity | `gemini-4-neon-low`/`medium`/`high`/`xhigh`, `gemini-4-carbon-low`/`medium`/`high`, `gemini-4-hydrogen-low`/`medium`/`high`/`xhigh`, `gemini-pro-orchestrator-neon`/`gemini-pro-orchestrator`/`gemini-pro-orchestrator-argon`, `claude-opus-5-5-low`/`medium`/`high`, `claude-sonnet-5-5-low`/`medium`/`high` 등 20개 | 모델 이름에 포함(따로 고르지 않음) |

- **Antigravity 요약 모델 순서:** `TEAMAI_AGY_MODEL` 환경 변수 → 웹 내 설정의 Antigravity 모델 → `.teamai/local.json`의 `summaryModel` 순이에요. 모두 없으면 기본 설정을 따라요.
- **Claude Code 참고:** `default`는 '내 기본값 따름'과 같아 목록에 없고, `claude-sonnet-5-5`·`claude-haiku-5-5`는 공식 문서 본문에서 확인하지 못해 뺐어요(대신 별칭 `sonnet`·`haiku`를 골라요). `max` 노력치는 설정 키 `effortLevel`로 받지 않는다는 문서 요약에 따라 뺐어요.

## 누구에게 좋은가

- **AI를 쓰는 팀원:** 프로젝트마다 다른 모델·노력치를 쓰거나, 세션 요약에 가벼운 모델을 쓰고 싶을 때 웹에서 한 번에 맞춰요. 내 컴퓨터 전역 기본값은 그대로 남아요.
- **AI를 안 쓰는 팀원:** 따로 설정할 필요가 없어요. 팀이 커밋해 둔 설정 파일이 있어도 개인 모델 값으로 덮어쓰지 않아요.

## 어떻게 쓰나

1. 개인 키(`tai_m_…`)로 웹에 접속해 **설정 → 팀·키 관리**를 열고 **내 디스코드 아이디** 아래 **AI별 작업 모델** 카드로 가요(팀 키 화면에는 보이지 않아요).
2. AI마다 모델과 노력치를 고르고 **저장**을 눌러요. Antigravity는 노력치가 붙은 모델 ID 하나를 골라요. 맨 위 **내 기본값 따름**으로 두거나 **모두 내 기본값으로**를 누르면 아무것도 쓰지 않아 각자 기본값을 따라요.
3. **내 세션 시작 명령으로 바로 열기:** **AI별 작업 모델** 카드 아래(또는 **시작하기** 2단계)의 **내 세션 시작 명령**을 복사해 저장소 맨 위에서 실행해요.
   - 시작: `bash .teamai/run.sh`
   - 이어하기(마지막 세션): `bash .teamai/run.sh --continue`
   - 다른 AI로 열려면 뒤에 `claude`·`codex`·`agy`를 붙여요. Windows는 **Git Bash**에서 실행해요.
4. **그냥 AI를 열었을 때:** 세션 시작(`SessionStart`)·끝(`Stop`, `SessionEnd`) 훅이 백그라운드로 서버(`/api/me/models`)에서 받아 `.teamai/models.json`과 이 프로젝트 설정에 반영해요(`bash .teamai/setup.sh` 실행 때도 바로 반영). 다만 세션 시작 훅이 돌 때는 이미 AI가 설정을 읽은 뒤일 수 있어서, **다음 AI 세션부터 확실히** 적용돼요(Claude Code가 세션 도중 설정 파일 변경을 바로 다시 읽는지는 확인하지 못했어요). Antigravity는 그냥 `agy`를 열면 요약에만 써요.
5. **확인(진단):** `bash .teamai/setup.sh --check`를 실행하면 `AI별 작업 모델(마지막으로 받은 값): Claude Code …·노력치 …, Codex …·노력치 …, Antigravity(요약만) …` 줄이 나와요. 이 기능은 키트 버전 `2026.12.08`부터 들어 있어요(이미 설치한 팀은 팀장이 한 줄 설치 명령을 다시 실행해 `.teamai/run.sh` 등을 커밋하고, 팀원이 `git pull`로 받아요).

### `.teamai/run.sh` 사용법과 옵션

`bash .teamai/run.sh [claude|codex|agy] [--card <카드 ID>] [--continue | --resume [<세션 ID>]] [넘길 인자…]`

- 실행 직전 서버(`/api/me/models`)에서 최신 값을 2초 안에(`TEAMAI_RUN_TIMEOUT`) 받아 보고, 받으면 `.teamai/models.json`과 프로젝트 설정에도 반영해요. 못 받거나 키·주소가 없으면 마지막으로 받아 둔 값을 써요.
- 실행 전 한 줄로 안내해요(`team-ai: claude --model sonnet --effort high · 서버에서 방금 받은 값`, 못 받았으면 `마지막으로 받은 값`, 비어 있으면 `옵션 없음(모두 내 기본값)`).
- 웹 값을 그 세션의 실행 옵션으로 붙이므로 설정 파일보다 먼저 적용되고 그 세션에만 쓰여요. 비어 있는 칸은 옵션을 붙이지 않아요. 이어하기에도 같은 규칙으로 옵션을 붙여, Codex·Antigravity가 이어할 때 기본 모델로 돌아가는 일을 막아요.

| AI | 시작 | `--continue` | `--resume <세션 ID>` |
| --- | --- | --- | --- |
| `claude` | `--model M --effort E` | `--continue` + 옵션 | `--resume <세션 ID>` + 옵션 |
| `codex` | `-m M -c model_reasoning_effort="E"` | `resume` + 옵션 + `--last` | `resume` + 옵션 + `<세션 ID>` |
| `agy` | `--model <노력치 포함 ID>` (`--effort` 안 붙임) | `--continue` + `--model …` | `--conversation <세션 ID>` + `--model …` |

- **AI를 생략했을 때 고르는 순서:** `TEAMAI_AGENT` → `.teamai/local.json`의 `agent` → 마지막으로 받은 내 에이전트(`.teamai/models.json`) → 서버 `/api/me`의 내 에이전트 → 이 컴퓨터에 하나만 깔린 AI 순이에요. 모두 아니면 `claude`·`codex`·`agy` 중 하나를 붙여 달라고 나와요.
- **카드·추가 인자·경로:** `--card <카드 ID>`는 스크립트 안에서 `TEAMAI_CARD`를 정하므로 PowerShell·cmd에서도 같은 명령을 써요(내 에이전트로 열려요). `--` 뒤 인자와 모르는 인자는 빈칸·한글을 포함해 그대로 넘기고, 저장소 맨 위에서 실행해요. 실행 파일은 `TEAMAI_CLAUDE_BIN`·`TEAMAI_CODEX_BIN`·`TEAMAI_AGY_BIN` → `PATH` → `~/.local/bin/claude` 순으로 찾아요(Windows Git Bash에서 `.cmd` 형태 `codex`의 `exec` 동작은 실기 확인하지 못했어요).

주의할 점은 이래요.

- **웹 값이 우선이에요.** 웹에 값이 있으면 세션 시작·끝마다 손으로 바꾼 값도 웹 값으로 덮어써요. 파일에서 직접 정하려면 웹 칸을 **내 기본값 따름**으로 비워요.
- **비운 뒤 되돌리기:** team-ai가 넣었던 값만 기억해 두었다가 웹을 비우면 그 값만 지우고 원래 넣어 둔 값으로 되돌려요. team-ai가 새로 만든 파일이 비게 되면 지워요. team-ai가 넣은 뒤 파일에서 손으로 바꾼 값은 웹을 비워도 지우지 않아요.
- **환경 변수·명령줄 옵션:** Claude Code의 `ANTHROPIC_MODEL`·`CLAUDE_CODE_EFFORT_LEVEL` 환경 변수나 `--model`·`--effort` 옵션은 설정 파일보다 먼저 적용돼요(`CLAUDE_CODE_EFFORT_LEVEL`은 공식 문서 요약에서만 확인했어요).
- **Codex 프로젝트 신뢰:** `.codex/config.toml`은 Codex가 신뢰한 프로젝트에서만 읽어요(훅이 도는 프로젝트라면 이미 신뢰한 상태예요).
- **커밋된 파일·깨진 파일·서버 오류:** 팀이 `.claude/settings.local.json`이나 `.codex/config.toml`을 커밋해 두었거나, JSON·TOML 값을 읽을 수 없으면 건드리지 않아요(`setup.sh --check`에 이유가 나와요, 요약용 값은 그대로 써요). 새로 만든 설정 파일이 무시 대상이 아니면 이 복제본의 `.git/info/exclude`에만 적어요. 서버가 꺼져 있으면 지난 값을 그대로 둬요.

## 화면 캡처

![AI별 작업 모델 설정과 내 세션 시작 명령](../../design/screenshots/24-agent-models-light.png)
