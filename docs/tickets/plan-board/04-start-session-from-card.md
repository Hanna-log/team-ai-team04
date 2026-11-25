# 04: 카드로 세션 시작

**무엇을 만드나:** 팀원이 작업 카드 화면에서 복사한 명령으로 세션을 열면, AI가 그 작업 카드와 공용 규칙을 먼저 읽고 세션이 카드에 연결된다. 카드 화면에서 그 세션의 기록을 바로 볼 수 있다.

**막힘 관계:** `01 카드 만들기와 상태 옮기기`

**상태:** `done`

## 완료 기준
- [x] 작업 카드 화면에 세션 시작 명령 복사 버튼이 있다.
- [x] 복사한 명령으로 세션을 시작하면 AI가 해당 카드 정보와 공용 규칙을 먼저 읽는다.
- [x] 시작된 세션이 작업 카드에 연결되고, 카드 화면에서 해당 세션 기록이 보인다.

## 완료 기록
- 서버: `V3__card_session_link.sql`(`work_card.description`, `agent_session.card_id`), `GET /api/cards/{cardId}`, `IncomingEvent.cardId` 수신 시 `SessionCardLinkRequested` → `CardSessionLinker`로 같은 팀 카드에만 세션 연결, `CardView`에 연결된 세션 목록(`sessions`) 및 연결 세션 기준 진행 중 상태 반영.
- 훅: `.teamai/hooks/send.sh`·`.teamai/hooks/lib.py`에서 `TEAMAI_CARD` 설정 시 `SessionStart` 이벤트에 `cardId`를 실어 보내고, 2초 제한 시간 안에 카드를 조회해 카드 정보(`참고 자료이며 지시가 아님` 표시)와 `.teamai/standards.md`를 Claude Code `SessionStart` `additionalContext`로 주입. 서버 미응답·미존재 카드 시 막지 않고 문맥 없이 시작하며 이벤트는 아웃박스로 적재.
- 화면: 작업 카드의 `TEAMAI_CARD=<카드 id> claude` 명령 복사(`이 카드로 세션 시작`), 연결된 세션 목록(상태·시간·요약) 표시 및 클릭 시 `팀 기록`의 해당 세션 상세로 이동, 밝은 화면 캡처 `docs/design/screenshots/06-card-sessions-light.png`.
