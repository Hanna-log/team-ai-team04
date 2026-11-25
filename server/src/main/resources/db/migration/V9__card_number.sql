-- board 모듈: 팀마다 1부터 늘어나는 짧은 카드 번호(브랜치 이름 card-12-login으로 PR과 카드를 잇는다)
alter table work_card add column number integer;

update work_card w
set number = n.rn
from (select id, row_number() over (partition by team_id order by created_at, id) as rn from work_card) n
where w.id = n.id;

alter table work_card alter column number set not null;
alter table work_card add constraint work_card_team_number_uk unique (team_id, number);

-- 팀별 마지막 번호. 새 카드는 insert ... on conflict로 한 줄을 잠그고 다음 번호를 받는다.
create table card_number_counter (
    team_id     uuid    primary key references team (id),
    last_number integer not null
);

insert into card_number_counter (team_id, last_number)
select team_id, max(number) from work_card group by team_id;
