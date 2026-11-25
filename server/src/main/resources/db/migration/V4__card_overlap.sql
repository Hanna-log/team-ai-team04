-- 겹침 기록: 세션이 끝날 때 그 세션의 바뀐 파일이 다른 팀원의 진행 중 카드(파일 범위·연결 세션의 바뀐 파일)와 겹친 결과
create table card_overlap
(
    id                uuid primary key,
    team_id           uuid        not null references team (id),
    source_session_pk uuid        not null references agent_session (id),
    source_member_id  uuid        not null,
    source_card_id    uuid references work_card (id),
    target_card_id    uuid        not null references work_card (id),
    target_member_id  uuid        not null,
    files             text        not null,
    detected_at       timestamptz not null,
    unique (source_session_pk, target_card_id)
);

create index card_overlap_target_idx on card_overlap (target_card_id, detected_at desc);
create index card_overlap_source_card_idx on card_overlap (source_card_id, detected_at desc);
