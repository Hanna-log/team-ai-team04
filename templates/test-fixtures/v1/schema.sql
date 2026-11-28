CREATE TABLE fixture_member (
    id bigint PRIMARY KEY,
    name text NOT NULL
);

CREATE TABLE fixture_activity (
    id bigint PRIMARY KEY,
    member_id bigint NOT NULL REFERENCES fixture_member (id),
    occurred_at timestamptz NOT NULL
);
