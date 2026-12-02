-- 팀 삭제 예정(ops/01): 값이 있으면 모든 키가 막히고, 30일 뒤 스케줄 작업이 팀 데이터를 실제로 지운다.
-- 원문 보존 기간(일): 비어 있으면 무기한. 기간이 지난 원문은 지운다(이벤트 행은 남김).
alter table team
    add column deletion_scheduled_at timestamptz,
    add column prompt_retention_days integer
        check (prompt_retention_days is null or prompt_retention_days in (30, 90, 180));
