-- 팀원 내보내기(team/01). 기록은 남기고 '나간 팀원'으로 표시한다.
-- 이름 유일은 남은 팀원끼리만 본다: 같은 이름으로 다시 추가하면 옛 기록과 합치지 않은 새 팀원이다.
alter table member add column removed_at timestamptz;

alter table member drop constraint member_team_id_name_key;

create unique index member_team_active_name_uq on member (team_id, name) where removed_at is null;
