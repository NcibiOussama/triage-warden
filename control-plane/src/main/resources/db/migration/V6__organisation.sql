-- Organisations: each client is an organisation with its own members.
-- A member is a Keycloak user (its "sub") with one role in the organisation.
create table organisation (
    id         uuid primary key,
    name       varchar(80) not null,
    created_at timestamp with time zone not null
);

create table membership (
    id              uuid primary key,
    organisation_id uuid         not null references organisation (id) on delete cascade,
    user_subject    varchar(255) not null,
    email           varchar(320),
    display_name    varchar(200),
    role            varchar(16)  not null check (role in ('OWNER', 'ADMIN', 'REVIEWER', 'VIEWER')),
    created_at      timestamp with time zone not null,
    unique (organisation_id, user_subject)
);

create index membership_subject_idx on membership (user_subject, created_at);

-- An invitation to join an organisation. Only the SHA-256 of the secret is
-- kept: the link itself is shown once, to the person who creates it.
create table invitation (
    id              uuid primary key,
    organisation_id uuid         not null references organisation (id) on delete cascade,
    email           varchar(320) not null,
    role            varchar(16)  not null check (role in ('OWNER', 'ADMIN', 'REVIEWER', 'VIEWER')),
    token_hash      varchar(64)  not null unique,
    created_at      timestamp with time zone not null,
    expires_at      timestamp with time zone not null,
    accepted_at     timestamp with time zone
);

create index invitation_organisation_idx on invitation (organisation_id, created_at);
