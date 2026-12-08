-- SAST and DAST together (roadmap B8c). A finding of a code scan and an
-- alert of a dynamic scan (ZAP) of the same project are linked when they
-- point to the same method and the same weakness: the code says it could
-- happen, the running application showed it. Each link joins one code
-- finding and one alert; a finding can have several links.
create table finding_link (
    code_finding_id uuid not null,
    web_finding_id  uuid not null,
    organisation_id uuid not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    linked_at       timestamp with time zone not null,
    primary key (code_finding_id, web_finding_id),
    -- Both findings belong to the organisation of the link.
    constraint finding_link_code_same_organisation
        foreign key (code_finding_id, organisation_id) references finding (id, organisation_id) on delete cascade,
    constraint finding_link_web_same_organisation
        foreign key (web_finding_id, organisation_id) references finding (id, organisation_id) on delete cascade
);

create index finding_link_web_idx on finding_link (web_finding_id);

alter table finding_link enable row level security;
alter table finding_link force row level security;
create policy organisation_only on finding_link
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);
