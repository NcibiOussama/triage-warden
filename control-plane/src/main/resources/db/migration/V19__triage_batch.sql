-- Triage a whole report (roadmap B6): one click triages every finding of a
-- report that has no verdict yet, one after the other, in the background.
--
-- A platform table, like scan_job: it holds only ids, counts and a status,
-- never client content, so the start-up clean-up can see every row. The code
-- always reads it filtered by organisation.
create table triage_batch (
    id              uuid primary key,
    organisation_id uuid         not null references organisation (id) on delete cascade,
    scan_id         uuid         not null references scan (id) on delete cascade,
    -- RUNNING, DONE, STOPPED, FAILED, INTERRUPTED
    status          varchar(12)  not null,
    -- Why a batch stopped early: a short code the console translates.
    error           varchar(40),
    total           integer      not null,
    done            integer      not null default 0,
    failed          integer      not null default 0,
    stop_requested  boolean      not null default false,
    started_by      varchar(320) not null,
    created_at      timestamp with time zone not null,
    finished_at     timestamp with time zone
);

create index triage_batch_scan_idx on triage_batch (scan_id, created_at);
-- One batch at a time per organisation: each one spends LLM tokens.
create unique index triage_batch_one_running_idx on triage_batch (organisation_id) where status = 'RUNNING';
