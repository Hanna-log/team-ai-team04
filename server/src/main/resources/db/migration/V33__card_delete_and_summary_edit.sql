create table session_summary_edit (
    id          uuid primary key,
    team_id     uuid        not null references team (id),
    session_pk  uuid        not null references agent_session (id),
    member_id   uuid        not null references member (id),
    edited_at   timestamptz not null,
    before_json text,
    after_json  text        not null
);
create index session_summary_edit_session_idx on session_summary_edit (session_pk, edited_at desc);

alter table agent_session
    add column summary_edited_at timestamptz;
