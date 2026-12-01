-- One imported scanner report.
create table scan (
    id             uuid primary key,
    name           varchar(200) not null,
    tool           varchar(100) not null,
    imported_at    timestamp with time zone not null,
    critical_count integer not null,
    high_count     integer not null,
    medium_count   integer not null,
    low_count      integer not null
);

-- One finding of a report. Deleting a scan deletes its findings.
-- severity_rank repeats the severity as a number (0 = critical), to sort by it.
create table finding (
    id            uuid primary key,
    scan_id       uuid          not null references scan (id) on delete cascade,
    rule_id       varchar(300)  not null,
    message       varchar(2000) not null,
    severity      varchar(16)   not null,
    severity_rank integer       not null,
    file_path     varchar(1000),
    start_line    integer,
    end_line      integer,
    snippet       varchar(4000)
);

create index finding_scan_idx on finding (scan_id, severity_rank);
