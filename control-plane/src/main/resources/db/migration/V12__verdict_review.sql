-- A reviewer's decision on a verdict of a model: what the right answer was.
-- Kept as history, even after the report is deleted, so the accuracy of each
-- model on the organisation's own findings is not lost. Only the newest
-- review of a verdict counts (a reviewer may change their mind).
-- Per organisation, under row-level security; never used by another one.
create table verdict_review (
    id              bigserial primary key,
    organisation_id uuid         not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    finding_id      uuid         not null,
    -- The verdict reviewed: its time tells it apart from a later triage.
    verdict_at      timestamp with time zone not null,
    provider_name   varchar(80)  not null,
    model           varchar(120) not null,
    model_verdict   varchar(20)  not null,
    confidence      integer      not null,
    correct_verdict varchar(20)  not null check (correct_verdict in ('TRUE_POSITIVE', 'FALSE_POSITIVE')),
    reviewer_subject varchar(255),
    reviewer_name   varchar(320) not null,
    at              timestamp with time zone not null default now()
);

create index verdict_review_finding_idx on verdict_review (organisation_id, finding_id, verdict_at, id);

alter table verdict_review enable row level security;
alter table verdict_review force row level security;
create policy organisation_only on verdict_review
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);
