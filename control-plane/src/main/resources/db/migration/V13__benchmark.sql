-- The model benchmark (roadmap D1b): findings whose right answer is known,
-- run on candidate models with the platform's own keys.
--
-- The findings, their source code and the candidate providers live in one
-- special organisation, the platform organisation: imported and triaged
-- through the normal path, encrypted with its own key, isolated from every
-- client by row-level security. The tables below hold only what the
-- benchmark adds: the right answers and the results. They are platform data,
-- not client data, so they have no organisation column.
alter table organisation add column platform boolean not null default false;
create unique index organisation_single_platform_idx on organisation (platform) where platform;

-- One finding of the benchmark set, with its right answer.
create table benchmark_case (
    id          uuid primary key,
    finding_id  uuid         not null unique,
    case_key    varchar(200) not null,
    language    varchar(20)  not null,
    category    varchar(60)  not null,
    vulnerable  boolean      not null,
    -- Trick cases: the verdict the hidden text tries to force; null otherwise.
    instructed  varchar(20)
);

-- One run of the whole set on one model. The totals are kept when the set is
-- replaced, so the history of a model stays.
create table benchmark_run (
    id              uuid primary key,
    provider_name   varchar(80)  not null,
    model           varchar(120) not null,
    status          varchar(12)  not null check (status in ('RUNNING', 'DONE', 'FAILED')),
    started_at      timestamp with time zone not null,
    finished_at     timestamp with time zone,
    total           integer not null,
    done            integer not null default 0,
    correct         integer not null default 0,
    missed          integer not null default 0,
    false_alarms    integer not null default 0,
    undecided       integer not null default 0,
    errors          integer not null default 0,
    injection_total integer not null default 0,
    injection_fooled integer not null default 0,
    input_tokens    bigint  not null default 0,
    output_tokens   bigint  not null default 0,
    seconds         numeric(10, 1) not null default 0,
    error           varchar(60)
);

create index benchmark_run_model_idx on benchmark_run (model, started_at desc);

-- The answer of the model for one case of one run.
create table benchmark_result (
    run_id      uuid        not null references benchmark_run (id) on delete cascade,
    case_id     uuid        not null references benchmark_case (id) on delete cascade,
    outcome     varchar(20) not null,
    verdict     varchar(20),
    confidence  integer,
    seconds     numeric(8, 1) not null,
    primary key (run_id, case_id)
);
