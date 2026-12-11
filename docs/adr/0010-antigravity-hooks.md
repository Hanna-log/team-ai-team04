# Antigravity는 저장소의 `.agents/hooks.json`으로 같은 `send.sh`를 부른다

Antigravity 팀원도 Claude Code·Codex와 같은 훅 스크립트(`.teamai/hooks/send.sh`, ADR 0001·0009)로 기록한다. 저장소에 `.agents/hooks.json`을 두고 각 명령에 `TEAMAI_AGENT=antigravity`를 붙인다. Antigravity 입력(camelCase)은 `lib.py`의 `from_antigravity`가 Claude Code 모양으로 바꾼다. 요약은 팀원 본인의 `agy -p --json-schema --output-format json`으로 만든다(ADR 0004). 사용자 전역 설정(`~/.gemini`)은 건드리지 않는다.

출처: Antigravity 공식 훅 문서 <https://antigravity.google/docs/hooks.md>(2026-11-26 확인). 로컬 `agy --help`(1.5.12: `-p`, `--output-format json`, `--json-schema`, `--model`, `--print-timeout`, `--disable-slash-commands`)와 `agy changelog`도 확인했다. 실제 `agy -p` 한 번(아주 짧은 프롬프트)으로 출력 봉투를 확인했다: `{"conversation_id", "status", "response", "structured_output", …}`. 대화 기록 줄 모양은 이 컴퓨터의 `transcript.jsonl` 키 이름만 확인했다(내용은 읽지 않음).

| 항목 | Claude Code | Antigravity |
|---|---|---|
| 설정 파일 | `.claude/settings.json` | `.agents/hooks.json`. 맨 위가 훅 이름(`team-ai`), 그 안에 이벤트 |
| 이벤트 | SessionStart, UserPromptSubmit, PreToolUse, PostToolUse, PostToolUseFailure, Stop, SessionEnd | SessionStart, PreInvocation, PostInvocation, PreToolUse, PostToolUse, Stop. **UserPromptSubmit·PostToolUseFailure·SessionEnd 없음** |
| 공통 입력 | `session_id`, `transcript_path`, `cwd` | `conversationId`, `transcriptPath`, `workspacePaths`, `artifactDirectoryPath`, `modelName`, `lastUserInput`. `cwd` 없음 |
| 프로젝트 폴더 | `CLAUDE_PROJECT_DIR` | 없음. `git rev-parse --show-toplevel`로 찾음 |
| 도구 | `tool_name`, `tool_input` | `toolCall.name`, `toolCall.args`(PascalCase), `stepIdx`. PostToolUse는 `error`(실패 시 글) |
| 셸 도구 | `Bash`의 `command` | `run_command`의 `CommandLine`, `Cwd` |
| 파일 편집 | `Edit`·`Write`의 `file_path` | 문서: `write_to_file`·`replace_file_content`·`multi_replace_file_content`의 `TargetFile`. CLI 기록에는 `write_file`의 `Path`도 보여 둘 다 받음 |
| 대화 기록 | `{type, message:{role, content}}` | `brain/<id>/.system_generated/logs/transcript.jsonl`: `{step_index, type:"USER_INPUT"|"PLANNER_RESPONSE"|"GENERIC", content, tool_calls:[{name,args}]}` |
| SessionStart 문맥 | `hookSpecificOutput.additionalContext` | `injectSteps:[{systemMessage:{systemMessage}}]` |
| PreToolUse 묻기·막기 | `permissionDecision: "ask"`·종료 코드 2 | `decision: "ask"`·`"deny"`(`reason`) |
| PostToolUse 출력 | 없음 | `{}`만 |
| Stop 막기 | `decision: "block"` | `decision: "continue"` + `reason`(시스템 메시지로 들어감). 화면 알림 칸 없음 |

결정:
- `PreInvocation`을 `UserPromptSubmit`으로 보낸다. 모델 호출마다 오므로 실행의 첫 호출(`invocationNum` 0)이거나 `lastUserInput`이 바뀐 때만 기록한다(마지막 프롬프트 해시를 `.teamai/agy-prompt/`에 둠). 원문은 `sharePrompts`가 켜진 때만 보낸다.
- `PostToolUse`의 `error`가 비어 있지 않으면 `PostToolUseFailure`로 바꿔 보낸다. 도구 이름은 `run_command`→`Bash`, 쓰기→`Write`, 바꾸기→`Edit`으로 맞춘다.
- `SessionEnd`가 없으므로 첫 이벤트에서 git 기준점을 저장하고, 바뀐 파일·요약은 매 Stop에서 보낸다.
- 작업 전 겹침은 `decision: "ask"`로 묻는다. 멈춤 겹침 알림과 아키텍처 검사의 통과·시간 초과 문구는 Stop에 화면 알림 칸이 없어 내지 않는다(서버에는 기록된다). 검사 실패는 `decision: "continue"`로 돌려준다.
- 위험 git 차단은 `{"decision":"deny"}`를 내고 종료 코드 2도 그대로 둔다.
- 요약용 `agy -p`는 빈 임시 폴더에서 돌려 저장소의 `.agents/hooks.json`을 다시 부르지 않게 하고 `TEAMAI_SUMMARY=1`도 붙인다. 모델은 `TEAMAI_AGY_MODEL` → 웹 값(`.teamai/models.json`) → `.teamai/local.json`의 `summaryModel` 순으로 처음 있는 값에 `--model`을 붙여 쓰고, 모두 없으면 팀원 기본 설정이다. Antigravity에는 프로젝트 단위 작업 모델 설정이 없어 전역 설정(`~/.gemini`)은 건드리지 않으며, 그냥 `agy`를 열면 요약에만 쓰고 `bash .teamai/run.sh agy`로 시작할 때만 작업 실행에도 `--model`을 붙인다(노력치는 모델 이름에 들어 있어 `--effort`는 붙이지 않는다).
- (포크 추가) 멈춤 겹침 알림과 아키텍처 검사의 실패(막기를 다 씀)·시간 초과 문구는 `.teamai/agy-notice/`에 모아 두었다가, 다음 질문의 `PreInvocation`에서 `injectSteps:[{errorMessage:{userMessage}}]`로 화면에만 띄운다(AI에게는 보내지 않고 실행도 멈추지 않는다). 공식 문서의 errorMessage는 `-p` 모드에서는 그 턴을 오류로 표시하므로, 알림이 쌓여 있을 때만 낸다.
- (포크 추가) 요약 횟수를 '줄이기'(reduced)로 고른 팀원은 세션 끝 훅이 없어 답변 끝 요약 간격을 30분 대신 10분으로 두고(기본값 every는 원래처럼 답변 끝마다 요약, '최소'(minimal)는 다른 AI가 세션 끝·브랜치 이동 때만 요약하는 것과 달리 Antigravity만 30분마다 요약), 다음에 아무 세션이나 시작할 때(SessionStart) 10분 넘게 쉬고 있는 지난 세션의 남은 구간을 요약한다(다른 AI도 강제 종료로 끝 신호가 없을 때 같은 방식).
- 확인 못 한 것: 훅에 주는 환경 변수와 명령의 작업 폴더는 문서에 없다. 출력 없는 PreToolUse 훅은 그냥 통과로 본다고 가정했다.
