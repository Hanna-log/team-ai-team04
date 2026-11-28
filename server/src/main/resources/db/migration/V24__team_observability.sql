create table observability_capacity (
    id integer primary key check (id = 1)
);
insert into observability_capacity values (1);

create table team_observability (
    team_id uuid primary key references team (id),
    mode varchar(8) not null,
    provider varchar(8),
    dashboard_url varchar(2048),
    slot integer unique check (slot between 1 and 5),
    key_hash varchar(64) unique,
    check (
        (mode = 'OFF' and provider is null and dashboard_url is null and slot is null and key_hash is null)
        or (mode = 'BASIC' and provider is null and dashboard_url is null and slot is not null)
        or (mode = 'EXTERNAL' and provider in ('GRAFANA', 'DATADOG') and provider is not null
            and dashboard_url is not null and slot is null and key_hash is null)
    )
);

create table observability_bucket (
    team_id uuid not null references team_observability (team_id),
    start_second bigint not null check (start_second % 30 = 0),
    requests integer not null check (requests between 0 and 10000000),
    errors integer not null check (errors between 0 and requests),
    latency_counts integer[] not null check (cardinality(latency_counts) = 9),
    primary key (team_id, start_second)
);
create index observability_bucket_retention_idx on observability_bucket (start_second);
