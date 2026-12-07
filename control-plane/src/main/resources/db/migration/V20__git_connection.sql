-- Git connection (roadmap B4a): an organisation connects GitHub through our
-- GitHub App, with read-only access to the repositories it picks, and scans
-- them without uploading a zip.
--
-- No token is stored: the platform asks GitHub for a short-lived
-- installation token (one hour) each time, signed with the App's private key.
create table git_connection (
    id              uuid primary key,
    organisation_id uuid         not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    -- GITHUB today; GITLAB comes with B4b.
    provider        varchar(10)  not null,
    installation_id bigint       not null,
    -- The GitHub user or organisation that installed the App.
    account_login   varchar(100) not null,
    account_type    varchar(20)  not null,
    created_by      varchar(320) not null,
    created_at      timestamp with time zone not null
);

create unique index git_connection_installation_idx on git_connection (organisation_id, provider, installation_id);

alter table git_connection enable row level security;
alter table git_connection force row level security;
create policy organisation_only on git_connection
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);

-- The "state" of an installation started from the console: it ties GitHub's
-- answer to the organisation and the user who asked, for ten minutes, and
-- can be used once. Only its hash is kept.
create table git_install_state (
    state_hash      varchar(64)  primary key,
    organisation_id uuid         not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    user_subject    varchar(255) not null,
    expires_at      timestamp with time zone not null
);

alter table git_install_state enable row level security;
alter table git_install_state force row level security;
create policy organisation_only on git_install_state
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);
