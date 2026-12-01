-- The verdict of the last triage of a finding. Deleting a finding (or its
-- scan) deletes its verdict.
create table triage_result (
    finding_id    uuid primary key references finding (id) on delete cascade,
    scan_id       uuid          not null,
    verdict       varchar(20)   not null,
    confidence    integer       not null,
    reason        varchar(1000) not null,
    provider_name varchar(80)   not null,
    model         varchar(120)  not null,
    created_at    timestamp with time zone not null
);

create index triage_result_scan_idx on triage_result (scan_id);
