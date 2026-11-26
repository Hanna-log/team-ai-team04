# 02: Antigravity 팀원의 세션도 같은 팀 기록·계획판에 남기기

**무엇을 만드나:** Antigravity(`agy`)를 쓰는 팀원도 저장소의 `.agents/hooks.json`으로 Claude Code·Codex 팀원과 같은 키와 `local.json`으로 세션을 기록한다. 기록 항목은 시작·프롬프트·도구·테스트·바뀐 파일·정해진 칸 요약이다. 팀 기록, 카드, PR 요약에는 에이전트가 'Antigravity'로 보인다. Antigravity 훅으로 안 되는 기능은 README의 "에이전트별 지원 기능" 표에 적는다.

**막힘 관계:** 01(Codex 지원) 다음 — 같은 방식을 따른다

**상태:** `done`

## 완료 기준
- [x] 조사: Antigravity 훅 이벤트·입력 필드·출력을 확인하고 출처와 Claude Code 비교표를 ADR 0010으로 남긴다
- [x] `.agents/hooks.json`이 같은 `.teamai/hooks/send.sh`를 `TEAMAI_AGENT=antigravity`로 부르고, 기록의 에이전트는 `antigravity`다
- [x] `lib.py`가 Antigravity 모양을 같은 이벤트로 바꾼다: `conversationId`, `toolCall.name/args`, `PreInvocation`→프롬프트(첫 호출·바뀐 입력만), `error`→도구 실패, `transcript.jsonl` 대화 기록. 첫 이벤트를 시작으로 본다
- [x] 요약: `agy -p --json-schema --output-format json`의 `structured_output`을 검사한다. `TEAMAI_SUMMARY=1`, 빈 임시 폴더, 가벼운 모델 선택(`summaryModel`·`TEAMAI_AGY_MODEL`)
- [x] 카드·규칙 문맥(`injectSteps`), 작업 전 겹침(`decision: ask`), 세션 끝 검사(`decision: continue`), 위험 git 차단(`decision: deny`)을 붙인다. 멈춤 겹침 알림·SessionEnd는 지원 안 됨으로 표에 적는다
- [x] 화면: 팀원 등록에서 Antigravity를 고를 수 있고, 세션 요약 자동 칸과 PR 요약에 'Antigravity'로 보인다
- [x] README에 Antigravity 팀원 설치 방법과 표의 Antigravity 칸을 적는다
- [x] 시험: `bash .teamai/hooks/tests/test_antigravity.sh`(예시 입력·가짜 agy), 기존 훅 시험 전부, 웹(Antigravity 표시), 서버(PR 요약 Antigravity)
