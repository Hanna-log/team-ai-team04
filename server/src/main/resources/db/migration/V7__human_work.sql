-- 사람 작업: 팀원이 AI 없이 직접 고친 파일. 로컬 git 훅(post-commit·post-checkout·post-merge)이 보낸 최신 스냅숏 하나만 둔다.
create table human_work
(
    member_id   uuid primary key,
    team_id     uuid        not null references team (id),
    files       text        not null,
    recorded_at timestamptz not null
);

create index human_work_team_idx on human_work (team_id, recorded_at desc);

-- 겹침 상대가 카드가 아니라 다른 팀원의 직접 작업일 수 있다(상대 카드 없음).
alter table card_overlap
    alter column target_card_id drop not null;
alter table card_overlap
    add column target_human_work boolean not null default false;
create unique index card_overlap_human_uq on card_overlap (source_session_pk, target_member_id) where target_human_work;
