-- GitLab connection (roadmap B4b): an organisation connects gitlab.com or its
-- own GitLab server with an access token it creates there, read-only.
--
-- Unlike GitHub, GitLab has no app we can install everywhere, so the token is
-- stored, encrypted with the organisation's own key (like LLM API keys).
alter table git_connection alter column installation_id drop not null;

-- The GitLab server, for example https://gitlab.com or https://git.bank.local.
alter table git_connection add column base_url varchar(255);

-- The access token, encrypted ("twenc1:…"); never sent back to the browser.
alter table git_connection add column token_encrypted text;

-- When GitLab says the token stops working, to warn before it does.
alter table git_connection add column token_expires_at date;

alter table git_connection add constraint git_connection_provider_fields check (
    (provider = 'GITHUB' and installation_id is not null and token_encrypted is null)
    or (provider = 'GITLAB' and installation_id is null and base_url is not null and token_encrypted is not null));

-- Connecting the same GitLab account again replaces its token.
create unique index git_connection_gitlab_idx on git_connection (organisation_id, base_url, account_login)
    where provider = 'GITLAB';
