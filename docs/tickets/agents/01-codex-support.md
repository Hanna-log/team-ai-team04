# 01: Codex 팀원의 세션도 같은 팀 기록·계획판에 남기기

**무엇을 만드나:** Codex를 쓰는 팀원도 저장소의 `.codex/hooks.json`을 한 번 신뢰하면 Claude Code 팀원과 같은 키와 `local.json`으로 세션을 기록한다. 기록 항목은 시작·프롬프트·도구·테스트·바뀐 파일·정해진 칸 요약이다. 팀 기록과 카드에는 에이전트가 'Codex'로 보인다. Codex 훅으로 안 되는 기능은 README의 "에이전트별 지원 기능" 표에 적는다.

**막힘 관계:** 없음 — 바로 시작 가능

**상태:** `done`

## 완료 기준
- [x] 조사: Codex 훅 이벤트와 입력 필드를 확인하고 출처와 Claude Code 비교표를 ADR 0009로 남긴다
- [x] `.codex/hooks.json`이 같은 `.teamai/hooks/send.sh`를 `TEAMAI_AGENT=codex`로 부르고, 기록의 에이전트는 `codex`다
- [x] `lib.py`가 Codex 모양을 같은 이벤트로 바꾼다: `apply_patch` 패치 본문의 파일 경로, 배열 명령, rollout 대화 기록. SessionStart가 없으면 첫 이벤트를 시작으로 본다. 바뀐 파일은 git 기준이다
- [x] 요약: `codex exec --output-schema`(엄격 스키마)로 정해진 칸을 받아 검사한다. JSON이 아니면 자유 문장으로 받는다. `TEAMAI_SUMMARY=1`, `--ephemeral`, 빈 임시 폴더에서 돈다
- [x] 카드·규칙 문맥, 멈춤 겹침 알림, 세션 끝 검사, 위험 git 차단을 Codex 훅에 붙인다. 작업 전 겹침은 `ask`가 안 되므로 경고만 하고 README 표에 적는다
- [x] 화면: 팀원 등록에서 Codex를 고를 수 있고, 세션 요약 자동 칸과 PR 요약에 'Codex'로 보인다
- [x] README에 Codex 팀원 설치 방법과 에이전트별 지원 기능 표를 적는다
- [x] 시험: `bash .teamai/hooks/tests/test_codex.sh`(예시 입력·가짜 codex), 기존 훅 시험 전부, 웹(Codex 표시), 서버(PR 요약 Codex)
