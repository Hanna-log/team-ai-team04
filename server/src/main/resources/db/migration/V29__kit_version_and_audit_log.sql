-- 키트 버전 차이 경고(ops/01): 팀원이 마지막으로 보낸 키트 버전과 원문 공유 상태.
-- kit_seen_at만 있고 kit_version이 비었으면 버전을 싣지 않는 옛 키트다.
alter table member
    add column kit_version   varchar(30),
    add column kit_seen_at   timestamptz,
    add column share_prompts boolean;

-- 감사 기록(ops/01): 누가·언제·무엇을·대상·IP 앞부분. 키 값은 남기지 않는다. 90일 지나면 지운다.
create table audit_log (
    id              uuid primary key,
    seq             bigint generated always as identity,
    team_id         uuid         not null references team (id),
    at              timestamptz  not null,
    actor_kind      varchar(20)  not null,
    actor_member_id uuid,
    actor_name      varchar(100),
    action          varchar(40)  not null,
    target          varchar(200),
    detail          varchar(300),
    ip_prefix       varchar(50)
);

create index audit_log_team_at_idx on audit_log (team_id, at desc, seq desc);
create index audit_log_at_idx on audit_log (at);

-- 틀린 키 잠금을 그 IP 앞부분에서 로그인한 팀의 감사 기록에 남기려고 로그인한 곳(앞부분만)을 둔다.
alter table web_session
    add column ip_prefix varchar(50);
