# 02: 작업 전 겹침 경고

**무엇을 만드나:** 내 AI가 다른 팀원과 겹치는 파일을 고치려 하면 고치기 전에 상대 팀원, 상대 카드, 파일명을 알려 준다. 매번 서버에 묻지 않고 받아 둔 목록(git 기준 바뀐 파일 포함)으로 검사하며, 계속 진행할 수 있고 그 사실이 남는다.

**막힘 관계:** `01 겹침 계산과 표시`

**상태:** `done`

**3단계로 미룸:** 겹침 경고를 무시한 사실을 카드 대화 흐름에 남기는 것은 기능 5(카드 대화)에서 구현한다.

## 완료 기준
- [x] 훅이 로컬에 받아 둔 다른 팀원의 진행 중 카드 범위와 git 기준 바뀐 파일 목록으로 도구 실행 전 겹침을 검사한다.
- [x] 겹침이 있으면 수정 전에 상대 팀원, 상대 카드, 겹치는 파일을 경고로 보여 준다.
- [x] 팀원이 경고를 무시하고 계속 진행할 수 있으며, 그 사실이 카드 활동 기록에 남는다.

## 완료 기록
- 받아 둔 목록: `send.sh`가 SessionStart·UserPromptSubmit에서 `GET /v1/overlap-watch`(기록 키, 같은 팀만)를 백그라운드로 받아 `.teamai/overlap-watch.json`에 저장한다. 실패하거나 응답이 깨지면 이전 목록을 쓴다.
- 고치기 전 검사: `.teamai/hooks/pre-edit.sh`(PreToolUse `Edit|Write|MultiEdit`)가 네트워크 없이 목록과 비교하고, 겹치면 `permissionDecision: "ask"`로 상대 팀원·카드·파일을 보여 준다. 같은 세션·같은 파일은 한 번만 묻는다. 목록이 없거나 깨졌으면 통과한다.
- 경로 맞추기: `lib.py path_matches`는 서버 `PathPatterns`와 같은 규칙이며 `.teamai/hooks/tests/path-pattern-cases.json`을 서버(`PathPatternsTest`)·훅 시험이 함께 쓴다.
- 계속하기: 사람이 허용해 도구가 실행되면 PostToolUse 이벤트에 `overlapContinuedCards`가 실려 아웃박스로 전송되고, 겹친 두 카드의 활동 기록(`card_activity`, V5)에 남아 계획판 카드에 보인다.
- 시험: `bash .teamai/hooks/tests/test_pre_edit.sh`, `OverlapContinueIntegrationTest`, `PlanBoardTab.test.tsx`. 캡처: `docs/design/screenshots/08-overlap-activity-light.png`.

