-- Same finding over time (roadmap B5). A project is scanned again and again;
-- a weakness that is still there must be recognised as the same one, so its
-- verdict and review are kept and the reviewers do not redo their work.
--
-- tracked_finding is one weakness of a project, whatever the scan. Each
-- finding row of a scan points to it. The fingerprint is a keyed hash
-- (HMAC with the organisation's key) of the rule, the file and the flagged
-- code, not of the line number, so code moving up or down still matches.
create table tracked_finding (
    id              uuid primary key,
    organisation_id uuid        not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    project_id      uuid        not null,
    fingerprint     varchar(64) not null,
    first_seen_at   timestamp with time zone not null,
    last_seen_at    timestamp with time zone not null,
    constraint tracked_finding_project_same_organisation
        foreign key (project_id, organisation_id) references project (id, organisation_id) on delete cascade
);

create unique index tracked_finding_fingerprint_idx on tracked_finding (project_id, fingerprint);

alter table tracked_finding enable row level security;
alter table tracked_finding force row level security;
create policy organisation_only on tracked_finding
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);

-- Findings from before B5 have no tracked finding: they are never matched.
alter table finding add column tracked_id uuid references tracked_finding (id) on delete set null;
-- True when the weakness was already known in the project before this scan.
alter table finding add column seen_before boolean not null default false;
create index finding_tracked_idx on finding (tracked_id);

-- Compared with the previous finished scan of the project; null when there
-- is none (the first scan, or a report from before B5).
alter table scan add column new_count integer;
alter table scan add column gone_count integer;

-- A verdict can be carried over from an earlier scan. origin_finding_id is
-- the finding the model really looked at: reviews are kept against it, so a
-- carried verdict shares its review and is counted once in model accuracy.
-- Null means the finding itself.
alter table triage_result add column origin_finding_id uuid;
