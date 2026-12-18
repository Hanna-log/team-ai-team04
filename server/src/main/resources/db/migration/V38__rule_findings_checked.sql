-- 숨은 지시 의심을 팀원이 확인 완료로 표시한 기록. 표시한 버전은 경고 띠에서 빠지고, 내용이 바뀐 새 버전은 다시 경고한다.
alter table rule_version add column checked_by_member_id uuid references member (id);
alter table rule_version add column checked_by_name varchar(100);
alter table rule_version add column checked_at timestamptz;
