alter table agent_session
    add column lifecycle_at numeric(26, 9),
    add column file_snapshot_at numeric(26, 9),
    add column file_snapshot_is_end boolean,
    add column file_snapshot_event_id uuid;

alter table session_file add column last_changed_order numeric(26, 9);
update session_file set last_changed_order = extract(epoch from last_changed_at);
alter table session_file alter column last_changed_order set not null;

-- Start/End are persisted, so the latest lifecycle state can be reconstructed.
-- An End wins a tie with a Start. Direct commits have their own lifecycle.
with latest_lifecycle as (
    select distinct on (member_id, session_id)
        member_id, session_id, occurred_at, event_type
    from agent_event
    where event_type in ('SessionStart', 'SessionEnd')
    order by member_id, session_id, occurred_at desc, (event_type = 'SessionEnd') desc
)
update agent_session s
set lifecycle_at = extract(epoch from e.occurred_at),
    closed = (e.event_type = 'SessionEnd')
from latest_lifecycle e
where s.member_id = e.member_id and s.session_id = e.session_id and s.commit_hash is null;

-- Old Stop/End rows do not say whether a snapshot was supplied, or what it
-- contained. Keep the existing files and protect them through the newest
-- possible snapshot time. A null event ID marks this conservative cutoff.
with latest_candidate as (
    select member_id, session_id, max(occurred_at) as occurred_at
    from agent_event
    where event_type in ('Stop', 'SessionEnd')
    group by member_id, session_id
)
update agent_session s
set file_snapshot_at = extract(epoch from e.occurred_at)
from latest_candidate e
where s.member_id = e.member_id and s.session_id = e.session_id and s.commit_hash is null;
