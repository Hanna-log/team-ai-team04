# 세션 요약은 팀원 본인의 에이전트가 백그라운드로 만든다

세션이 끝날 때(`Stop`, `SessionEnd`) 서버가 별도 LLM을 호출하지 않고, 팀원 컴퓨터에서 `.teamai/hooks/summarize.sh`가 백그라운드로 본인의 코딩 에이전트(`claude -p`, `codex exec`, `agy -p`)를 실행해 짧은 한국어 요약을 만든 뒤 `POST /v1/sessions/{sessionId}/summary`로 보낸다. 이렇게 하면 서버 측 LLM API 비용이 들지 않고 대화 흐름(`transcript_path`)이 팀원 컴퓨터 밖으로 나가지 않으며, 요약 프로세스에는 `TEAMAI_SUMMARY=1`을 붙여 훅 재귀 기록을 막는다. 팀 공용 LLM 키(BYOK) 서버 요약은 나중 단계 기능으로 남긴다.

요약에 쓰는 모델과 노력치는 팀원이 웹 내 설정(`GET /api/me/models`, `.teamai/models.json`에 저장)에서 고른 값이 있을 때만 옵션으로 붙인다. 비어 있으면('내 기본값 따름') 옵션을 붙이지 않아 팀원 기본 설정을 따른다.

- **Claude Code:** `claude -p`에 `--model <값>`, `--effort <값>`을 붙인다.
- **Codex:** `codex exec`에 `-m <값>`, `-c model_reasoning_effort="<값>"`을 붙인다.
- **Antigravity:** `agy -p`에 `--model <값>`을 붙이며, 순서는 `TEAMAI_AGY_MODEL` → 웹 내 설정의 Antigravity 모델 → `.teamai/local.json`의 `summaryModel` 순이다(노력치는 모델 이름에 포함되어 따로 붙이지 않는다).

`send.sh`는 `SessionStart`·`Stop`·`SessionEnd`에 백그라운드로 `/api/me/models`를 받아 반영하고(`setup.sh` 실행 때도 즉시 반영), 서버가 꺼져 있거나 응답이 올바르지 않으면 직전에 받아 둔 `.teamai/models.json`을 유지한다.
