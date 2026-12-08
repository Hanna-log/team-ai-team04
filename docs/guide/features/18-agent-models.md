# AI별 작업 모델

> 이 프로젝트에서만 쓸 AI별 모델과 노력치를 웹에서 고르고, 비워 두면 내 기본값을 따라요.

## 무엇을 하나

기록 키로 접속한 팀원이 **설정 → 팀·키 관리**의 **AI별 작업 모델** 카드에서 Claude Code·Codex·Antigravity별로 쓸 모델과 노력치를 드롭다운으로 골라요. 고른 값은 이 프로젝트 설정에만 들어가고, 내 컴퓨터 전체 설정(`~/.claude`, `~/.codex`, `~/.gemini`)은 바꾸지 않아요.

| AI | 적용 범위 | 들어가는 곳 (이 프로젝트만) | 요약 옵션 |
| --- | --- | --- | --- |
| Claude Code | 작업 + 요약 | `.claude/settings.local.json`의 `model`·`effortLevel` | `claude -p --model --effort` |
| Codex | 작업 + 요약 | `.codex/config.toml` 맨 위 `model`·`model_reasoning_effort` | `codex exec -m -c model_reasoning_effort=…` |
| Antigravity | 요약만 | 설정 파일 안 씀(프로젝트 단위 작업 모델 설정 없음) | `agy -p --model` |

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

1. 기록 키(`tai_m_…`)로 웹에 접속해 **설정 → 팀·키 관리**를 열고 **내 디스코드 아이디** 아래 **AI별 작업 모델** 카드로 가요(팀 키 화면에는 보이지 않아요).
2. AI마다 모델과 노력치를 고르고 **저장**을 눌러요. Antigravity는 노력치가 붙은 모델 ID 하나를 골라요. 맨 위 **내 기본값 따름**으로 두거나 **모두 내 기본값으로**를 누르면 아무것도 쓰지 않아 각자 기본값을 따라요.
3. 세션 시작(`SessionStart`)·끝(`Stop`, `SessionEnd`) 훅이 백그라운드로 서버(`/api/me/models`)에서 받아 `.teamai/models.json`과 이 프로젝트 설정에 반영해요. `bash .teamai/setup.sh`를 실행할 때도 바로 반영돼요.
4. **반영 시점:** 세션 시작 훅이 돌 때는 이미 AI가 설정을 읽은 뒤일 수 있어요. 그래서 바꾼 값은 **다음 AI 세션부터 확실히** 적용돼요(Claude Code가 세션 도중 설정 파일 변경을 바로 다시 읽는지는 확인하지 못했어요).
5. **확인(진단):** `bash .teamai/setup.sh --check`를 실행하면 `AI별 작업 모델(마지막으로 받은 값): Claude Code …·노력치 …, Codex …·노력치 …, Antigravity(요약만) …` 줄이 나와요. 이 기능은 키트 버전 `2026.12.08`부터 들어 있어요.

주의할 점은 이래요.

- **웹 값이 우선이에요.** 웹에 값이 있으면 세션 시작·끝마다 손으로 바꾼 값도 웹 값으로 덮어써요. 파일에서 직접 정하려면 웹 칸을 **내 기본값 따름**으로 비워요.
- **비운 뒤 되돌리기:** team-ai가 넣었던 값만 기억해 두었다가 웹을 비우면 그 값만 지우고 원래 넣어 둔 값으로 되돌려요. team-ai가 새로 만든 파일이 비게 되면 지워요. team-ai가 넣은 뒤 파일에서 손으로 바꾼 값은 웹을 비워도 지우지 않아요.
- **환경 변수·명령줄 옵션:** Claude Code의 `ANTHROPIC_MODEL`·`CLAUDE_CODE_EFFORT_LEVEL` 환경 변수나 `--model`·`--effort` 옵션은 설정 파일보다 먼저 적용돼요(`CLAUDE_CODE_EFFORT_LEVEL`은 공식 문서 요약에서만 확인했어요).
- **Codex 프로젝트 신뢰:** `.codex/config.toml`은 Codex가 신뢰한 프로젝트에서만 읽어요(훅이 도는 프로젝트라면 이미 신뢰한 상태예요).
- **커밋된 파일·깨진 파일·서버 오류:** 팀이 `.claude/settings.local.json`이나 `.codex/config.toml`을 커밋해 두었거나, JSON·TOML 값을 읽을 수 없으면 건드리지 않아요(`setup.sh --check`에 이유가 나와요, 요약용 값은 그대로 써요). 새로 만든 설정 파일이 무시 대상이 아니면 이 복제본의 `.git/info/exclude`에만 적어요. 서버가 꺼져 있으면 지난 값을 그대로 둬요.

## 화면 캡처

![AI별 작업 모델 설정 화면](../../design/screenshots/24-agent-models-light.png)
