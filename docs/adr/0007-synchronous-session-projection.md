# 세션 집계는 비동기 리스너 대신 같은 트랜잭션 안에서 동기로 반영한다

Spring Modulith의 기본 관례인 `@ApplicationModuleListener`(비동기·별도 트랜잭션) 대신, `SessionProjector`는 `@EventListener`와 `Propagation.MANDATORY`를 사용해 `AgentEventRecorded` 발행과 같은 트랜잭션 안에서 `agent_session`, `session_file`, `session_test_run`을 즉시 갱신한다. 훅 호출 직후 팀원이 웹의 기록 연결 확인이나 팀 타임라인을 새로고침했을 때 지연 없이 곧바로 최신 세션·파일·테스트 집계가 보여야 하고, 동시 훅 호출 경쟁은 `INSERT ... ON CONFLICT DO NOTHING`과 행 잠금(`PESSIMISTIC_WRITE`)으로 제어할 수 있기 때문이다.

## Considered Options

- **`@ApplicationModuleListener` 비동기 프로젝션**: 이벤트 발행 테이블 관리 비용이 추가되고, 훅 응답 직후 조회 시 반영 지연이 생긴다.
- **조회 시점마다 `agent_event` 실시간 집계**: 쓰기 구조는 단순하지만 이벤트가 쌓일수록 팀 타임라인 조회 쿼리가 느려지고 세션 요약 부착 지점이 모호해진다.
