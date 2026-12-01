-- An LLM provider that the platform can call, as configured in Settings.
-- The API key is stored encrypted (AES-256-GCM); the clear key is never saved.
create table llm_provider (
    id                 uuid primary key,
    name               varchar(80)  not null unique,
    kind               varchar(32)  not null,
    base_url           varchar(300) not null,
    model              varchar(120) not null,
    api_key_ciphertext varchar(1024),
    api_key_last4      varchar(4),
    is_default         boolean      not null default false,
    created_at         timestamp with time zone not null
);
