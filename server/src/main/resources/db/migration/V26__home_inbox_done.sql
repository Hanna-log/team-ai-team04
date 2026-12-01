-- 홈 화면 '나에게 온 것'을 처리한 표시. 팀원마다 항목 키(예: handoff:<카드>:<넘겨받은 때>) 하나에 한 줄.
create table home_inbox_done (
    id        uuid primary key,
    team_id   uuid         not null references team (id),
    member_id uuid         not null references member (id),
    item_key  varchar(120) not null,
    done_at   timestamptz  not null,
    unique (member_id, item_key)
);
