-- 편집 중: IntelliJ 확장이 1분마다 보내는 '저장 안 했거나 git 명령 없이 고치는 중인 파일' 스냅숏(팀원별 최신 하나).
-- git 훅의 human_work와 따로 두어 서로 덮지 않으며, 몇 분 동안 새 보고가 없으면 겹침·지금 작업 중에서 빠진다.
create table human_editing
(
    member_id   uuid primary key,
    team_id     uuid        not null references team (id),
    files       text        not null,
    recorded_at timestamptz not null
);

create index human_editing_team_idx on human_editing (team_id, recorded_at desc);
