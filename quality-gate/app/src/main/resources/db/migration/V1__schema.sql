-- Portable subset (SQLite): uuids as text, JSON as text, timestamps as ISO-8601 text, no schema prefix.

create table app_credentials (
    id                 integer primary key check (id = 1),
    app_id             bigint not null,
    slug               text not null,
    client_id          text not null,
    client_secret_enc  text not null,
    webhook_secret_enc text not null,
    private_key_enc    text not null,
    smee_url           text,
    created_at         timestamp not null
);

create table installation (
    id            bigint primary key,
    account_login text not null,
    created_at    timestamp not null,
    deleted_at    timestamp
);

create table repository (
    id              bigint primary key,
    installation_id bigint not null references installation (id),
    owner           text not null,
    name            text not null,
    default_branch  text not null,
    active          boolean not null default true
);

create table job (
    id                text primary key,
    repository_id     bigint not null references repository (id),
    sha               text not null,
    trigger_kind      text not null,
    pr_number         integer,
    pr_base_sha       text,
    pr_head_repo_fork boolean not null default false,
    config_key        text not null,
    status            text not null,
    depends_on_job_id text references job (id),
    check_run_id      bigint,
    created_at        timestamp not null,
    started_at        timestamp,
    finished_at       timestamp,
    error             text
);

create unique index ux_job_dedup
    on job (repository_id, sha, trigger_kind, coalesce(pr_number, 0), config_key)
    where status not in ('cancelled');

create table analysis_run (
    id               text primary key,
    job_id           text not null references job (id),
    repository_id    bigint not null references repository (id),
    sha              text not null,
    ref              text,
    pr_number        integer,
    base_run_id      text references analysis_run (id),
    baseline_sha     text,
    config_key       text not null,
    config_snapshot  text,
    config_hash      text,
    toolset_version  text,
    tool_versions    text,
    status           text not null,
    gate             text,
    scores           text,
    kloc             numeric,
    log              text,
    started_at       timestamp,
    finished_at      timestamp
);

create table finding (
    id              text primary key,
    run_id          text not null references analysis_run (id),
    fingerprint     text not null,
    tool            text not null,
    rule            text not null,
    rule_url        text,
    category        text not null,
    severity        text not null,
    file            text,
    line            integer,
    end_line        integer,
    message         text not null,
    baseline_status text,
    in_diff         boolean not null default false,
    gating          boolean not null default false,
    first_seen_sha  text,
    first_seen_at   timestamp,
    auto_fixable    boolean not null default false,
    evidence        text,
    remediation     text
);

create index ix_finding_run_fingerprint on finding (run_id, fingerprint);

create table raw_report (
    id      integer primary key,
    run_id  text not null references analysis_run (id),
    tool    text not null,
    name    text not null,
    content blob
);
