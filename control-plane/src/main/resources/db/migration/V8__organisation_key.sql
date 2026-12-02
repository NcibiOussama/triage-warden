-- One data key per organisation (AES-256), stored wrapped: encrypted with the
-- master key that only the application has (TRIAGEWARDEN_SECRETS_KEY).
-- The data key encrypts the organisation's source files, code snippets and
-- LLM API keys. Deleting this row makes all of them unreadable for good.
create table organisation_key (
    organisation_id uuid primary key
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    wrapped_key     varchar(200) not null,
    created_at      timestamp with time zone not null
);

alter table organisation_key enable row level security;
alter table organisation_key force row level security;
create policy organisation_only on organisation_key
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);

-- Encrypted values are longer than the text (base64, plus nonce and tag).
alter table source_file alter column content type text;
alter table finding alter column snippet type text;
