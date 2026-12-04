-- Scan workers (roadmap B2): the platform runs the scanners on a client's
-- code, in a separate, locked-down container.
--
-- scan_job is the queue. It is a platform table: it holds only ids, a status
-- and times, never client content, so the worker's claim can look across
-- organisations. The code always reads it filtered by organisation.
create table scan_job (
    id              uuid primary key,
    organisation_id uuid         not null references organisation (id) on delete cascade,
    scan_id         uuid         not null references scan (id) on delete cascade,
    -- QUEUED, RUNNING, DONE, FAILED, TIMED_OUT, CANCELLED
    status          varchar(12)  not null,
    -- Why a job failed: a short code the console translates.
    error           varchar(40),
    -- SHA-256 of the one-time token the worker got with the job.
    token_hash      varchar(64),
    created_at      timestamp with time zone not null,
    started_at      timestamp with time zone,
    heartbeat_at    timestamp with time zone,
    finished_at     timestamp with time zone
);

create unique index scan_job_scan_idx on scan_job (scan_id);
create index scan_job_queue_idx on scan_job (status, created_at);
create index scan_job_organisation_idx on scan_job (organisation_id, status);

-- The code to scan: a zip, encrypted with the organisation's key. Client
-- content, so row-level security applies. Deleted when the job ends.
create table scan_job_input (
    job_id          uuid primary key references scan_job (id) on delete cascade,
    organisation_id uuid  not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    content         bytea not null
);

alter table scan_job_input enable row level security;
alter table scan_job_input force row level security;
create policy organisation_only on scan_job_input
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);
