-- 연동 키(GitHub Action용, ADR 0014): 팀마다 하나, 해시만 저장. 폐기하면 NULL.
ALTER TABLE team ADD COLUMN integration_key_hash VARCHAR(64) UNIQUE;
ALTER TABLE team ADD COLUMN integration_key_prefix VARCHAR(10);
ALTER TABLE team ADD COLUMN integration_key_created_at TIMESTAMPTZ;

-- PR 리뷰: GitHub 리뷰 id로 한 번만 저장한다.
CREATE TABLE pr_review (
    id UUID PRIMARY KEY,
    team_id UUID NOT NULL REFERENCES team (id),
    card_id UUID NOT NULL REFERENCES work_card (id),
    github_review_id BIGINT NOT NULL,
    pr_number INT NOT NULL,
    pr_url VARCHAR(500),
    author_login VARCHAR(100) NOT NULL,
    bot BOOLEAN NOT NULL,
    state VARCHAR(20) NOT NULL,
    body TEXT,
    submitted_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    UNIQUE (team_id, github_review_id)
);
CREATE INDEX pr_review_card_idx ON pr_review (card_id, submitted_at);
CREATE INDEX pr_review_team_received_idx ON pr_review (team_id, received_at);

-- 줄 단위 의견: GitHub 의견 id로 한 번만 저장한다.
CREATE TABLE pr_review_comment (
    id UUID PRIMARY KEY,
    review_id UUID NOT NULL REFERENCES pr_review (id) ON DELETE CASCADE,
    team_id UUID NOT NULL REFERENCES team (id),
    card_id UUID NOT NULL REFERENCES work_card (id),
    github_comment_id BIGINT NOT NULL,
    author_login VARCHAR(100) NOT NULL,
    bot BOOLEAN NOT NULL,
    path VARCHAR(500),
    line INT,
    body TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (team_id, github_comment_id)
);
CREATE INDEX pr_review_comment_card_idx ON pr_review_comment (card_id, created_at);
