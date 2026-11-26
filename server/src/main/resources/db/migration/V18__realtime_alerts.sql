-- 실시간 디스코드 알림: 팀원 디스코드 아이디, 알림 종류별 켜기/끄기, 같은 알림 반복을 막는 보낸 기록.
alter table member add column discord_user_id varchar(20);

create table alert_setting (
    team_id         uuid primary key references team (id),
    overlap_enabled boolean     not null default true,
    rules_enabled   boolean     not null default true,
    check_enabled   boolean     not null default true,
    updated_at      timestamptz not null
);

-- dedup_key: 겹침은 "보낸 사람:받는 사람:파일(또는 card:카드)", 규칙은 버전 ID, 검사는 세션 ID.
create table alert_sent (
    team_id   uuid         not null references team (id),
    dedup_key varchar(600) not null,
    sent_at   timestamptz  not null,
    primary key (team_id, dedup_key)
);
