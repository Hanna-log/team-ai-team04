# 01: 실시간 디스코드 알림 + 사람에게도 겹침 알림

**무엇을 만드나:** 겹침·공용 규칙 승인 요청·세션 끝 검사 실패가 생기는 즉시 팀 디스코드 채널로 알린다. 겹침이 생기면 원래 그 파일을 작업하던 팀원을 @로 불러서, AI를 쓰지 않는 팀원도 누가 자기 파일을 고치기 시작했는지 바로 안다.

**막힘 관계:** `daily-digest/01 매일 팀 진행 요약`(웹훅 주소·보내는 코드), `overlap-rules/07 사람 작업도 겹침에 넣기`, `intellij/01 IntelliJ 확장 첫 버전`(편집 중 기록)

**상태:** `done`

## 결정 (오너, 2026-11-26)
- 매일 요약과 같은 웹훅 주소와 같은 화면(팀·키 관리)을 쓴다. 알림 종류별 켜고 끄기는 팀 키로, 기본은 모두 켜짐.
- 팀원 디스코드 아이디는 본인이 자기 기록 키로 넣고 지운다. 팀 키와 본인만 볼 수 있다. 없으면 이름만 쓰고 @는 뺀다.
- 카드 댓글 @이름 부르기는 카드 대화 티켓에서 한다(이번 범위 아님).

## 완료 기준
- [x] 누군가(AI 세션, IntelliJ 편집 중, 직접 커밋) 다른 팀원이 작업 중인 파일을 건드리기 시작하면 원래 작업하던 팀원을 @로 부르는 메시지가 간다. 카드 범위로만 겹치면 "건드릴 파일 범위와 겹쳐요"로 구분한다.
- [x] 공용 규칙 변경이 승인을 기다리면 바꾼 사람을 뺀 팀원을 부른다.
- [x] 세션 끝 아키텍처·N+1 검사가 실패한 채로 세션이 끝나면 그 팀원과 카드에 대해 알린다.
- [x] 같은 두 사람·같은 파일(또는 카드 범위)의 겹침은 2시간에 한 번만, 한꺼번에 겹친 파일은 한 메시지로 묶는다.
- [x] 알림은 수집 API 응답 뒤 별도 스레드에서 보내고, 실패하면 로그만 남기고 몇 번 다시 시도한 뒤 포기한다.
- [x] 메시지에는 파일 경로, 이름, 카드 번호·제목, 검사 이름만 들어간다(프롬프트 원문·코드·검사 요약·커밋 메시지 없음). 다른 팀 데이터는 섞이지 않는다.
- [x] 팀·키 관리 화면에 알림 종류별 켜기/끄기, '알림 시험 보내기', 팀원별 디스코드 아이디(팀 키) / '내 디스코드 아이디'(기록 키)가 있다.

## 만든 것
- 서버 `dev.teamai.alerts` 모듈(`common`, `team`, `ingest`, `session`, `board`, `rules`, `digest`에 의존). `AlertService`가 `SessionFilesSettled`(AI 세션), `AgentEventRecorded`(직접 작업: `ide-editing` = IntelliJ, `commit` = 커밋, 그 밖 = git / `SessionEnd`·`ArchCheck` = 검사 실패), `RuleChangePending`(rules 모듈이 새로 발행)을 커밋 뒤에 받아 자기 스레드 풀에서 처리한다.
- 겹침 상대 찾기는 출처와 상관없이 board의 `OverlapTargets.find`(진행 중 카드의 범위·연결 세션 파일, 카드 없는 AI 세션, 직접 작업). 다음 티켓(IntelliJ 풍선 알림·트리 표시)도 이걸 쓸 수 있다. 저장되는 겹침 기록(`card_overlap`)은 그대로다.
- V18: `member.discord_user_id`, `alert_setting`(행이 없으면 모두 켜짐), `alert_sent(team_id, dedup_key, sent_at)` — `insert … on conflict … where sent_at < cutoff`로 한 번만 잡는다.
- API: `GET·PATCH /api/teams/{teamId}/alerts`, `POST …/alerts/test`(팀 키 전용), `PUT /api/me/discord`(기록 키 전용, 17~20자리 숫자, 빈 값이면 지움). 팀원 목록의 `discordUserId`는 팀 키와 본인에게만 보인다.
- 설정: `teamai.web-url`(웹 주소, 없으면 링크 생략, 링크는 `?tab=board&card=N`·`?tab=now`·`?tab=rules`), `teamai.alerts.retry-delays-ms`(기본 `2000,10000` = 3번 시도).
- 디스코드 `allowed_mentions.users`에 부를 팀원만 넣어 @everyone·역할 부르기는 막는다.
- 화면 캡처: [`docs/design/screenshots/18-realtime-alerts-light.png`](../../design/screenshots/18-realtime-alerts-light.png)
