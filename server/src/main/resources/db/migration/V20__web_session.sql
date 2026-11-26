-- 웹 화면 로그인 세션(ADR 0013). 토큰 원문은 저장하지 않고 SHA-256 해시만 둔다.
-- 기록 키 세션은 member_key_id, 팀 키 세션은 team_key_hash로 만든 키를 기억해 키를 다시 발급하면 함께 끝난다.
create table web_session (
    id            uuid primary key,
    token_hash    varchar(64) not null unique,
    team_id       uuid        not null references team (id),
    member_id     uuid references member (id),
    member_key_id uuid references member_key (id),
    team_key_hash varchar(64),
    created_at    timestamptz not null,
    last_used_at  timestamptz not null,
    expires_at    timestamptz not null
);

create index web_session_team_idx on web_session (team_id);
create index web_session_member_idx on web_session (member_id);
