-- The source files that the findings of a scan point to, when the source code
-- was uploaded with the report. Only those files are kept, not the whole
-- archive. Deleting a scan deletes them.
create table source_file (
    id      uuid primary key,
    scan_id uuid            not null references scan (id) on delete cascade,
    path    varchar(1000)   not null,
    content varchar(600000) not null,
    unique (scan_id, path)
);

alter table scan add column source_files integer not null default 0;

-- What the model was shown for a verdict: the whole file, the method around
-- the finding, a few lines around it, or only the snippet of the report.
alter table triage_result add column context_kind varchar(16) not null default 'snippet';
alter table triage_result add column context_lines integer not null default 0;
