-- rules: 공용 규칙 파일의 버전 이력. 팀에서 처음 받은 버전이 기준(BASELINE), 그 뒤 변경은 승인 대기(PENDING).
-- 같은 파일·같은 내용(해시)은 팀마다 한 번만 남긴다(여러 팀원이 같은 내용을 보내도 한 번).
create table rule_version
(
    id           uuid primary key,
    team_id      uuid        not null references team (id),
    path         varchar(1000) not null,
    version_no   integer     not null,
    content_hash varchar(64) not null,
    content      text        not null,
    truncated    boolean     not null default false,
    status       varchar(20) not null,
    member_id    uuid references member (id),
    member_name  varchar(100),
    occurred_at  timestamptz not null,
    received_at  timestamptz not null,
    unique (team_id, path, content_hash),
    unique (team_id, path, version_no)
);

create index rule_version_team_status_idx on rule_version (team_id, status);
