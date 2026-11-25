-- rules: 공용 규칙 승인. 승인 대기(PENDING)를 다른 팀원이 승인하면 APPROVED(그 파일의 새 기준),
-- 승인한 버전보다 오래된 승인 대기는 SUPERSEDED(대체됨)로 정리한다. 승인 기록(누가, 언제)을 남긴다.
alter table rule_version
    add column approved_by_member_id uuid references member (id),
    add column approved_by_name      varchar(100),
    add column approved_at           timestamptz;
