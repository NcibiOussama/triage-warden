-- Isolation of the organisations, enforced by PostgreSQL itself.
--
-- Every table with client data gets the organisation it belongs to. The
-- application connects as a limited user (see afterMigrate.sql) and tells
-- PostgreSQL, on every connection, which organisation it works for:
--
--     select set_config('app.organisation_id', '<uuid>', false)
--
-- Row-level security then shows and changes only that organisation's rows.
-- With no organisation set, a query sees no row at all. Even a bug in our
-- code (a forgotten "where") cannot reach another organisation's data.

-- 1. The column, on every table with client data.
alter table scan           add column organisation_id uuid references organisation (id) on delete cascade;
alter table finding        add column organisation_id uuid references organisation (id) on delete cascade;
alter table source_file    add column organisation_id uuid references organisation (id) on delete cascade;
alter table triage_result  add column organisation_id uuid references organisation (id) on delete cascade;
alter table activity_event add column organisation_id uuid references organisation (id) on delete cascade;
alter table llm_provider   add column organisation_id uuid references organisation (id) on delete cascade;

-- 2. Data from before organisations existed goes to the oldest organisation.
--    Without any organisation, it cannot belong to anyone and is deleted.
update scan set organisation_id = (select id from organisation order by created_at limit 1);
update llm_provider set organisation_id = (select id from organisation order by created_at limit 1);
update finding f set organisation_id = s.organisation_id from scan s where f.scan_id = s.id;
update source_file f set organisation_id = s.organisation_id from scan s where f.scan_id = s.id;
update activity_event e set organisation_id = s.organisation_id from scan s where e.scan_id = s.id;
update triage_result t set organisation_id = f.organisation_id from finding f where t.finding_id = f.id;
delete from triage_result where organisation_id is null;
delete from scan where organisation_id is null;
delete from llm_provider where organisation_id is null;

-- 3. Required, and filled in by PostgreSQL from the connection: the code
--    never writes it, so it cannot write a wrong one.
do $$
declare
    t text;
begin
    foreach t in array array['scan', 'finding', 'source_file', 'triage_result', 'activity_event', 'llm_provider']
    loop
        execute format('alter table %I alter column organisation_id set default '
                       'nullif(current_setting(''app.organisation_id'', true), '''')::uuid', t);
        execute format('alter table %I alter column organisation_id set not null', t);
    end loop;
end $$;

create index scan_organisation_idx on scan (organisation_id, imported_at);
create index llm_provider_organisation_idx on llm_provider (organisation_id);

-- 4. A child row belongs to the same organisation as its parent. The usual
--    foreign keys do not look at row-level security, so these compound keys
--    make sure a finding can never point to another organisation's report.
alter table scan add constraint scan_id_organisation_key unique (id, organisation_id);
alter table finding add constraint finding_id_organisation_key unique (id, organisation_id);
alter table finding add constraint finding_scan_same_organisation
    foreign key (scan_id, organisation_id) references scan (id, organisation_id) on delete cascade;
alter table source_file add constraint source_file_scan_same_organisation
    foreign key (scan_id, organisation_id) references scan (id, organisation_id) on delete cascade;
alter table activity_event add constraint activity_event_scan_same_organisation
    foreign key (scan_id, organisation_id) references scan (id, organisation_id) on delete cascade;
alter table triage_result add constraint triage_result_finding_same_organisation
    foreign key (finding_id, organisation_id) references finding (id, organisation_id) on delete cascade;

-- 5. Provider names are unique in an organisation, not across all of them.
alter table llm_provider drop constraint llm_provider_name_key;
alter table llm_provider add constraint llm_provider_organisation_name_key unique (organisation_id, name);

-- 6. Row-level security. FORCE applies it to the owner of the tables too;
--    only a superuser (used for migrations, never by the application) skips it.
do $$
declare
    t text;
begin
    foreach t in array array['scan', 'finding', 'source_file', 'triage_result', 'activity_event', 'llm_provider']
    loop
        execute format('alter table %I enable row level security', t);
        execute format('alter table %I force row level security', t);
        execute format('create policy organisation_only on %I '
                       'using (organisation_id = nullif(current_setting(''app.organisation_id'', true), '''')::uuid) '
                       'with check (organisation_id = nullif(current_setting(''app.organisation_id'', true), '''')::uuid)',
                       t);
    end loop;
end $$;
