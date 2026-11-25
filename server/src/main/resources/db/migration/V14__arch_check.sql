-- 세션 끝 아키텍처 검사의 마지막 결과(통과·실패·시간 초과). 옛 세션은 비어 있다.
alter table agent_session add column arch_result      varchar(10);
alter table agent_session add column arch_summary     varchar(2000);
alter table agent_session add column arch_duration_ms bigint;
alter table agent_session add column arch_checked_at  timestamptz;
