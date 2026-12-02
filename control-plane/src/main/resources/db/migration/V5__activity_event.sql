-- The activity log of a report: every step the platform took, in order.
-- The console shows it as a live log. Deleting a scan deletes its log.
-- "code" names the event; "params" holds its values as JSON. The values can
-- come from outside (file names, rule names) and are shown as plain text.
create table activity_event (
    id         bigserial primary key,
    scan_id    uuid          not null references scan (id) on delete cascade,
    finding_id uuid,
    at         timestamp with time zone not null,
    level      varchar(10)   not null,
    code       varchar(60)   not null,
    params     varchar(4000) not null
);

create index activity_event_scan_idx on activity_event (scan_id, id);
