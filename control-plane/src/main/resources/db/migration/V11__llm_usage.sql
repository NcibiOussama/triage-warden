-- The token meter: one line per LLM call, with the tokens the provider
-- counted (or an estimate when it sent none). Numbers only: no prompt, no
-- answer. Per organisation, under row-level security like all client data.
create table llm_usage (
    id              bigserial primary key,
    organisation_id uuid        not null
        default nullif(current_setting('app.organisation_id', true), '')::uuid
        references organisation (id) on delete cascade,
    at              timestamp with time zone not null default now(),
    provider_name   varchar(80)  not null,
    model           varchar(120) not null,
    input_tokens    bigint       not null check (input_tokens >= 0),
    output_tokens   bigint       not null check (output_tokens >= 0),
    estimated       boolean      not null,
    finding_id      uuid
);

create index llm_usage_organisation_idx on llm_usage (organisation_id, at);

alter table llm_usage enable row level security;
alter table llm_usage force row level security;
create policy organisation_only on llm_usage
    using (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid)
    with check (organisation_id = nullif(current_setting('app.organisation_id', true), '')::uuid);

-- The monthly token limit of an organisation, set by a platform admin.
-- Null: the default limit of the configuration applies.
alter table organisation add column monthly_token_limit bigint check (monthly_token_limit >= 0);
