-- Projects (roadmap B1): a project groups the reports of one code base over
-- time. Every report belongs to exactly one project of its organisation.
create table project (
    id              uuid primary key,
    organisation_id uuid         not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    name            varchar(80)  not null,
    description     varchar(500),
    created_at      timestamp with time zone not null,
    constraint project_id_organisation_key unique (id, organisation_id)
);

-- Names are unique in an organisation, whatever the case.
create unique index project_organisation_name_idx on project (organisation_id, lower(name));

alter table project enable row level security;
alter table project force row level security;
create policy organisation_only on project
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);

-- The reports from before projects go to a "Default project" of their
-- organisation, so nothing is lost.
alter table scan add column project_id uuid;
insert into project (id, organisation_id, name, created_at)
    select gen_random_uuid(), organisation_id, 'Default project', now()
    from (select distinct organisation_id from scan) with_reports;
update scan set project_id = (select p.id from project p where p.organisation_id = scan.organisation_id);
alter table scan alter column project_id set not null;

-- A report can only belong to a project of its own organisation. Deleting
-- a project deletes its reports (and, with them, their findings).
alter table scan add constraint scan_project_same_organisation
    foreign key (project_id, organisation_id) references project (id, organisation_id) on delete cascade;
create index scan_project_idx on scan (project_id, imported_at);
