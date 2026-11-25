-- board: 카드 상태 이동도 활동 기록에 남긴다(매일 진행 요약의 "카드 이동")
alter table card_activity
    add column from_status varchar(20),
    add column to_status   varchar(20);

create index card_activity_team_idx on card_activity (team_id, occurred_at);
create index card_overlap_team_idx on card_overlap (team_id, detected_at);
create index agent_session_team_last_idx on agent_session (team_id, last_event_at);

-- digest: 팀마다 디스코드 웹훅 설정 하나. 웹훅 주소는 보내려면 원문이 필요해 그대로 두고, API·화면에는 끝 4글자만 보인다.
create table digest_setting
(
    team_id     uuid primary key references team (id),
    webhook_url text        not null,
    send_hour   integer     not null default 9 check (send_hour between 0 and 23),
    enabled     boolean     not null default true,
    updated_at  timestamptz not null
);

-- digest: 팀·날짜(한국 시간)마다 한 줄. 보내기 전에 먼저 잡아 같은 날 두 번(서버 재시작 포함) 보내지 않는다.
create table digest_delivery
(
    team_id     uuid        not null references team (id),
    digest_date date        not null,
    claimed_at  timestamptz not null,
    result      varchar(20),
    primary key (team_id, digest_date)
);
