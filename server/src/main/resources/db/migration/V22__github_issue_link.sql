alter table work_card
    add column github_repository_id bigint,
    add column github_issue_id bigint,
    add column github_issue_number integer,
    add column github_issue_title text,
    add column github_issue_state varchar(10),
    add column github_issue_assignees text,
    add column github_issue_url text,
    add column github_issue_updated_at timestamptz,
    add constraint work_card_github_issue_id_uk unique (team_id, github_repository_id, github_issue_id),
    add constraint work_card_github_issue_number_uk unique (team_id, github_repository_id, github_issue_number);
