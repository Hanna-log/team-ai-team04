-- 아키텍처 검사 실패 종류(예: n-plus-one = 쿼리 수 상한 초과). 옛 훅은 보내지 않아 null.
alter table agent_session add column arch_kind varchar(20);
