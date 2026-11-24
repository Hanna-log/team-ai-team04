-- team 모듈
create table team (
    id              uuid primary key,
    name            varchar(100) not null,
    team_key_hash   varchar(64)  not null unique,
    created_at      timestamptz  not null
);

create table member (
    id          uuid primary key,
    team_id     uuid         not null references team (id),
    name        varchar(50)  not null,
    agent       varchar(30)  not null,
    created_at  timestamptz  not null,
    unique (team_id, name)
);

create table member_key (
    id          uuid primary key,
    member_id   uuid        not null references member (id),
    key_hash    varchar(64) not null unique,
    key_prefix  varchar(16) not null,
    created_at  timestamptz not null,
    revoked_at  timestamptz
);

create index member_key_member_idx on member_key (member_id);

-- ingest 모듈: 훅이 보낸 이벤트 원본(정제된 필드만)
create table agent_event (
    id               uuid primary key,
    team_id          uuid         not null,
    member_id        uuid         not null,
    client_event_id  varchar(100) not null,
    session_id       varchar(100) not null,
    event_type       varchar(40)  not null,
    agent            varchar(30)  not null,
    occurred_at      timestamptz  not null,
    received_at      timestamptz  not null,
    tool_name        varchar(100),
    file_path        varchar(1000),
    test_command     varchar(1000),
    test_result      varchar(10),
    detail           varchar(100),
    -- 프롬프트 원문: 본인이 sharePrompts=true로 켰을 때만 채워진다. 본인 키로만 조회된다.
    prompt           text,
    unique (member_id, client_event_id)
);

create index agent_event_member_idx on agent_event (member_id, received_at desc);
create index agent_event_session_idx on agent_event (member_id, session_id, occurred_at);

-- session 모듈: 이벤트를 세션 단위로 묶은 결과
create table agent_session (
    id              uuid primary key,
    team_id         uuid         not null,
    member_id       uuid         not null,
    session_id      varchar(100) not null,
    agent           varchar(30)  not null,
    started_at      timestamptz  not null,
    ended_at        timestamptz,
    closed          boolean      not null default false,
    last_event_at   timestamptz  not null,
    prompt_count    integer      not null default 0,
    tool_count      integer      not null default 0,
    tests_passed    integer      not null default 0,
    tests_failed    integer      not null default 0,
    summary         text,
    summary_at      timestamptz,
    unique (member_id, session_id)
);

create index agent_session_team_idx on agent_session (team_id, last_event_at desc);

create table session_file (
    id               uuid primary key,
    session_pk       uuid          not null references agent_session (id),
    path             varchar(1000) not null,
    change_count     integer       not null,
    last_changed_at  timestamptz   not null,
    unique (session_pk, path)
);

create table session_test_run (
    id           uuid primary key,
    session_pk   uuid          not null references agent_session (id),
    command      varchar(1000) not null,
    result       varchar(10)   not null,
    occurred_at  timestamptz   not null
);

create index session_test_run_session_idx on session_test_run (session_pk, occurred_at);
