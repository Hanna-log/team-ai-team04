-- 카드 활동 기록: 작업 전 겹침 경고를 보고 계속하기를 고른 사실을 겹친 두 카드 모두에 남긴다
create table card_activity
(
    id             uuid primary key,
    team_id        uuid        not null references team (id),
    card_id        uuid        not null references work_card (id),
    kind           varchar(40) not null,
    member_id      uuid        not null,
    with_card_id   uuid references work_card (id),
    with_member_id uuid,
    file_path      text        not null,
    occurred_at    timestamptz not null
);

create index card_activity_card_idx on card_activity (card_id, occurred_at desc);
