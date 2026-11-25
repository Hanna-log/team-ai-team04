-- 작업 카드 설명과 카드-세션 연결
alter table work_card
    add column description text;

alter table agent_session
    add column card_id uuid references work_card (id);

create index agent_session_card_idx on agent_session (card_id, last_event_at desc);
