INSERT INTO fixture_member (id, name) VALUES (101, 'Fixture Member');

INSERT INTO fixture_activity (id, member_id, occurred_at) VALUES
    (201, 101, TIMESTAMPTZ '2025-01-01 09:00:00+00'),
    (202, 101, TIMESTAMPTZ '2025-01-01 09:05:00+00'),
    (203, 101, TIMESTAMPTZ '2025-01-01 09:10:00+00'),
    (204, 101, TIMESTAMPTZ '2025-01-01 09:15:00+00');
