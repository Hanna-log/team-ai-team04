-- 팀원이 웹에서 고친 세션 요약의 이력: 누가, 언제, 고치기 전과 후({summary, structured} JSON 글).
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

-- 마지막으로 사람이 요약을 고친 때(웹에 '고침' 표시).
alter table agent_session
    add column summary_edited_at timestamptz;
