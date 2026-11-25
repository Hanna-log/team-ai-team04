# 01: 매일 팀 진행 요약

**무엇을 만드나:** 매일 정한 시간에 팀 채널로 팀원별 어제 세션 요약, 작업 카드 이동, 겹침을 모아 보내 스탠드업을 대신한다. 서버에서 AI를 부르지 않고 이미 있는 세션 요약으로 만든다.

**막힘 관계:** `없음 — 바로 시작 가능`

**상태:** `done`

## 결정 (오너, 2026-11-25)
- 팀 채널 방식은 **디스코드 웹훅**으로 정했다. 목적은 스탠드업 대신: 아침에 "어제 누가 뭘 했고, 오늘 무엇이 남았고, 어디가 겹치는지"를 디스코드에서 본다.
- 팀 키로만 웹훅 주소·보내는 시각(기본 오전 9시, 한국 시간)·켜고 끄기를 설정하고, 저장한 주소는 끝 몇 글자만 보인다.

## 완료 기준
- [x] 매일 정해진 시각에 팀원별 어제 세션 요약, 작업 카드 상태 이동, 겹침 내역이 팀 채널로 전송된다.
- [x] 요약 본문은 서버에서 별도 AI 호출 없이 이미 저장된 세션 요약과 카드·겹침 기록을 모아 생성된다.

## 구현 메모
- 서버 `dev.teamai.digest` 모듈(`common`, `team`, `session`, `board`에 의존). 설정 API `GET·PATCH /api/teams/{teamId}/digest`, 시험 `POST /api/teams/{teamId}/digest/test`(팀 키 전용).
- 카드 상태 이동을 `card_activity`(`STATUS_CHANGED`, `from_status`·`to_status`)에 새로 남긴다(V10). 그 전 이동은 요약에 나오지 않는다.
- 하루 한 번: `digest_delivery(team_id, digest_date)`를 보내기 전에 잡는다. 실패해도 그날은 다시 보내지 않고 다음 날 새로 보낸다.
- 스케줄러는 매분 돌며 한국 시간으로 보내는 시각이 지난 팀을 보낸다(늦게 켜진 서버도 그날 안에 보냄). `teamai.digest.scheduler.enabled=false`로 끌 수 있다.
- 웹훅 주소는 보내려면 원문이 필요해 DB에 평문으로 두고, API·화면에는 끝 4글자만 보인다. 허용 접두사는 `teamai.digest.webhook-prefixes`(기본 디스코드 주소만).
- 메시지 예시: [`docs/design/daily-digest-example.md`](../../design/daily-digest-example.md)
