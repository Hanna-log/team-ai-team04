# 세션 요약은 팀원 본인의 에이전트가 백그라운드로 만든다

세션이 끝날 때(`Stop`, `SessionEnd`) 서버가 별도 LLM을 호출하지 않고, 팀원 컴퓨터에서 `.teamai/hooks/summarize.sh`가 백그라운드로 본인의 코딩 에이전트(`claude -p` 등)를 실행해 짧은 한국어 요약을 만든 뒤 `POST /v1/sessions/{sessionId}/summary`로 보낸다. 이렇게 하면 서버 측 LLM API 비용이 들지 않고 대화 흐름(`transcript_path`)이 팀원 컴퓨터 밖으로 나가지 않으며, 요약 프로세스에는 `TEAMAI_SUMMARY=1`을 붙여 훅 재귀 기록을 막는다. 팀 공용 LLM 키(BYOK) 서버 요약은 나중 단계 기능으로 남긴다.
