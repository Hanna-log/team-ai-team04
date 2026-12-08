# Codex는 저장소의 `.codex/hooks.json`으로 같은 `send.sh`를 부른다

Codex 팀원도 Claude Code와 같은 훅 스크립트(`.teamai/hooks/send.sh`, ADR 0001)로 기록한다. 저장소에 `.codex/hooks.json`을 두고 각 명령에 `TEAMAI_AGENT=codex`를 붙인다. Codex 입력의 다른 점은 `lib.py`에서 같은 이벤트로 바꾼다. 요약은 팀원 본인의 `codex exec --output-schema`로 만든다(ADR 0004). 사용자 전역 설정(`~/.codex`)은 건드리지 않고, 웹 내 설정의 Codex 모델·노력치는 이 프로젝트의 `.codex/config.toml`에만 반영한다. Codex는 신뢰한 프로젝트 훅·설정만 실행하므로 팀원이 `/hooks`에서 한 번 신뢰한다.

출처: Codex 공식 훅 문서 <https://developers.openai.com/codex/hooks>(→ learn.chatgpt.com/docs/hooks, 2026-11-26 확인). 로컬 `codex --version` 0.171.0과 `codex exec --help`(`--output-schema`, `-o`, `--ephemeral`, `--sandbox`, `--skip-git-repo-check`)도 함께 확인했다.

| 항목 | Claude Code | Codex |
|---|---|---|
| 설정 파일 | `.claude/settings.json` | `.codex/hooks.json`(신뢰한 프로젝트만, 바뀌면 다시 신뢰) |
| 이벤트 | SessionStart, UserPromptSubmit, PreToolUse, PostToolUse, PostToolUseFailure, Stop, SessionEnd | 같은 이름에서 **PostToolUseFailure 없음**. PermissionRequest, Interrupt, Pre/PostCompact 등은 추가로 있음 |
| 공통 입력 | `session_id`, `transcript_path`, `cwd`, `hook_event_name` | 같음. `transcript_path`는 null일 수 있음. `model`, 턴 이벤트의 `turn_id`가 더 있음 |
| 프로젝트 폴더 | `CLAUDE_PROJECT_DIR` | 없음. 명령은 세션 `cwd`에서 돌기 때문에 `git rev-parse --show-toplevel`로 찾음 |
| 셸 도구 | `tool_name: "Bash"`, `tool_input.command`(문자열) | 같은 `Bash`, `tool_input.command` |
| 파일 편집 | `Edit`·`Write`·`MultiEdit`의 `tool_input.file_path` | `apply_patch`의 `tool_input.command`(패치 본문, `*** Update File: 경로`) |
| 대화 기록 | `{type, message:{role, content}}` JSONL | rollout JSONL `{type:"response_item", payload:{type:"message"…|"function_call"…}}` |
| SessionStart 문맥 | `hookSpecificOutput.additionalContext` | 같음 |
| PreToolUse 묻기 | `permissionDecision: "ask"` | **지원 안 됨**(실패로 보고 계속 실행). `deny`, `additionalContext`, `systemMessage`는 됨 |
| Stop 막기 | `decision: "block"` → 이유를 AI에게 돌려줌 | 같은 모양. 이어서 할 새 프롬프트가 됨. Stop 출력은 JSON만 됨 |
| SessionEnd 제한 시간 | 설정값 | 기본 1초, 최대 3초. `reason`은 늘 `other` |

결정:
- SessionStart가 없거나 놓쳐도 Codex 세션의 **첫 이벤트**에서 git 기준점을 저장한다. 이미 있으면 그대로 둔다.
- `local.json`의 `agent`는 Claude Code와 같이 쓰므로, 에이전트는 훅 명령의 `TEAMAI_AGENT=codex`로 정한다. 없으면 Codex만 주는 `turn_id`·`apply_patch`로 알아본다.
- 작업 전 겹침은 막지 않는 경고(`systemMessage` + `additionalContext`)로만 알린다. 억지로 `deny`해서 묻기를 흉내 내지 않는다.
- 요약용 `codex exec`는 빈 임시 폴더에서 `--ephemeral --sandbox read-only`로 돌린다. 저장소 훅을 다시 부르지 않고, 대화 기록 파일을 남기지 않기 위해서다. `TEAMAI_SUMMARY=1`도 그대로 붙인다. 웹 내 설정(`.teamai/models.json`)에 Codex 모델·노력치가 있으면 `-m <값>`·`-c model_reasoning_effort="<값>"`을 붙이고, 비어 있으면 붙이지 않아 팀원 기본 설정을 따른다. OpenAI 엄격 스키마는 모든 칸을 `required`로 두어야 하므로 빈 값을 허용하고, 길이·개수는 `validate_structured`가 자른다.
- 웹 내 설정에서 Codex 모델·노력치를 고르면 `.codex/config.toml` 맨 위(첫 `[표]` 앞)의 `model`·`model_reasoning_effort`만 넣거나 바꾸고 다른 줄은 그대로 둔다. 커밋된 파일이거나 읽을 수 없는 값이면 건드리지 않으며, 비우면 team-ai가 넣은 값만 지우거나 원래 값으로 되돌린다.
