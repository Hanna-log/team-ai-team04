-- 카드 대화의 팀원 댓글. 자동 항목(세션·직접 작업·겹침·검사·카드 활동)은 기존 기록을 모아 보여 주고 여기에는 댓글만 남긴다.
create table card_comment (
    id         uuid primary key,
    team_id    uuid          not null references team (id),
    card_id    uuid          not null references work_card (id),
    member_id  uuid          not null references member (id),
    body       varchar(2000) not null,
    created_at timestamptz   not null,
    edited_at  timestamptz
);

create index card_comment_card_idx on card_comment (card_id, created_at);

-- 실시간 알림 '멘션' 종류(기본 켜짐).
alter table alert_setting add column mention_enabled boolean not null default true;
