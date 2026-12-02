-- The audit trail: who did what, when, in an organisation. Append-only.
--
-- Three locks keep it so:
-- 1. Row-level security has a policy to read and a policy to add, and none
--    to change or delete: those see no row.
-- 2. The application's database user loses the rights to change, delete and
--    empty the table (afterMigrate.sql).
-- 3. A trigger refuses any change or delete, even by the owner of the table.
--
-- No "on delete cascade" from organisation: deleting an organisation with an
-- audit is refused until data deletion (roadmap F4) decides how long an audit
-- is kept.
create table audit_event (
    id              bigserial primary key,
    organisation_id uuid         not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id),
    at              timestamp with time zone not null default now(),
    actor_subject   varchar(255),
    actor_name      varchar(320) not null,
    action          varchar(60)  not null,
    target          varchar(200),
    details         varchar(2000) not null default '{}',
    ip              varchar(64)
);

create index audit_event_organisation_idx on audit_event (organisation_id, id desc);

alter table audit_event enable row level security;
alter table audit_event force row level security;
create policy organisation_read on audit_event for select
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);
create policy organisation_add on audit_event for insert
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);

create function audit_event_append_only() returns trigger
    language plpgsql as $$
begin
    raise exception 'audit_event is append-only: rows cannot be changed or deleted';
end $$;

create trigger audit_event_no_change before update or delete on audit_event
    for each row execute function audit_event_append_only();
create trigger audit_event_no_truncate before truncate on audit_event
    for each statement execute function audit_event_append_only();
