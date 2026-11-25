# 01: 겹침 계산과 표시

**무엇을 만드나:** 다른 팀원의 진행 중 작업 카드 파일 범위나 세션에서 git 기준 바뀐 파일과 겹치면, 세션이 끝날 때 경고하고 계획판의 두 카드에 겹침 표시와 기록이 남는다.

**막힘 관계:** `plan-board/04 카드로 세션 시작`

**상태:** `done`

**3단계로 미룸:** 상대 팀원에게 알림을 보내는 기능은 기능 10(알림 봇) 도입 시 연동한다.

## 완료 기준
- [x] 세션 종료 시 git 기준 바뀐 파일 목록을 다른 팀원의 진행 중 카드 파일 범위 및 바뀐 파일과 비교해 겹침을 계산한다.
- [x] 겹침이 감지되면 세션 종료 시점에 경고가 출력된다.
- [x] 계획판의 겹친 두 작업 카드에 겹침 표시와 기록이 남는다(2단계에서는 계획판 화면 표시만).

## 완료 기록
- 서버: Stop·SessionEnd의 `changedFiles` 반영 뒤 `SessionFilesSettled`(session) → `OverlapDetector`(board)가 같은 팀 다른 팀원의 진행 중 카드 범위·연결 세션 파일과 비교해 `card_overlap`(V4)에 기록. 경로 패턴 맞추기는 `dev.teamai.board.PathPatterns`.
- 훅: `send.sh`가 바뀐 파일을 보낸 Stop·SessionEnd 뒤 `GET /v1/sessions/{sessionId}/overlaps`를 1초 연결·2초 제한으로 읽고 `lib.py overlap-warning`이 `systemMessage` 알림만 출력(막지 않음, 서버 꺼짐 시 조용히 종료).
- 화면: 계획판 카드에 `겹침 · <팀원>의 <카드>` 표시와 겹침 기록(시각·상대·파일). 밝은 화면 캡처 `docs/design/screenshots/07-overlap-light.png`.
