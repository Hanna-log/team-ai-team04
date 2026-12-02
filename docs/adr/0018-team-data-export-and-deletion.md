# 0018. 팀 데이터 내보내기·실제 삭제는 teamdata 모듈이 SQL로 다룬다

- 상태: 채택 (2026-12-01)
- 관련: [ADR 0005](0005-spring-modulith-archunit.md), [ops/01](../tickets/ops/01-prepilot-hardening.md)

## 배경
시범 운영 전에 팀이 자기 데이터를 통째로 받고, 팀을 지우면 30일 뒤 정말 지워져야 한다. 팀 데이터는 team·ingest·session·board·rules·home·alerts·digest·observability 표에 흩어져 있다. 모듈마다 내보내기·지우기 메서드를 만들면 모든 모듈을 고쳐야 하고, 모듈이 표를 더할 때마다 빠뜨리기 쉽다. 외래 키는 대부분 `on delete cascade`가 아니다.

## 결정
- 새 `dev.teamai.teamdata` 모듈(의존: common, team, ingest)이 내보내기와 실제 삭제를 맡는다. 다른 모듈은 이 모듈에 의존하지 않는다.
- **내보내기**는 팀 범위 `SELECT`를 JSON 파일로 묶은 zip이다. 이름에 `hash`·`token`·`key_prefix`가 든 칸은 빼고, 팀원은 고른 칸만 담는다. 원문은 공유를 켠 것만 서버에 있으므로 그것만 담긴다.
- **실제 삭제**는 DB 카탈로그(`information_schema`, `pg_constraint`)에서 `team_id` 칸과 외래 키를 읽어 팀 범위 표를 정하고, 자식 표부터 지운다. 다른 모듈이 표를 더해도 `team_id` 칸이나 팀 범위 표를 가리키는 외래 키가 있으면 함께 지워진다.
- **원문 보존 기간** 정리는 원문 주인인 ingest의 공개 메서드(`EventService.clearPromptsBefore`)를 부른다(행은 남기고 원문만 지운다).
- 삭제 예정·되살리기·보존 기간 값은 팀 행에 있으므로 team 모듈(`TeamService`)이 맡는다. 삭제 예정 팀의 키는 `TeamService`의 키 해석에서 모두 401이 된다.

## 결과
- 모듈 Java 경계(Modulith `verify()`)는 그대로지만, teamdata는 다른 모듈의 표 이름·칸 이름을 SQL로 안다. 표 이름을 바꾸면 내보내기 목록(`TeamDataService.EXPORTS`)도 고쳐야 한다(통합 시험이 잡는다).
- 팀 범위가 아닌 표(예: `observability_capacity`)는 지우지 않는다. 외래 키가 돌고 돌면 삭제가 실패하고 로그를 남긴다.
