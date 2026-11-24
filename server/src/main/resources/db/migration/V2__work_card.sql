-- board 모듈: 계획판의 작업 카드
create table work_card (
    id           uuid primary key,
    team_id      uuid          not null references team (id),
    title        varchar(200)  not null,
    status       varchar(20)   not null,
    assignee_id  uuid          references member (id),
    due_date     date,
    -- 건드릴 파일 범위: 줄바꿈으로 구분한 경로 패턴(예: auth/**). 겹침 감지가 나중에 쓴다.
    file_scope   text          not null default '',
    created_at   timestamptz   not null,
    updated_at   timestamptz   not null,
    constraint work_card_status_check check (status in ('TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE'))
);

create index work_card_team_idx on work_card (team_id, created_at);
