-- Enforcing the levels of the providers (roadmap D1c, part 2).
-- An admin accepts once the risk of a provider that is ALLOWED (below the
-- bar) or not measured yet. A new key, model or address forgets it.
alter table llm_provider add column warning_accepted_by varchar(320);
alter table llm_provider add column warning_accepted_at timestamp with time zone;

-- The level of the provider when the verdict was given: a verdict of a model
-- that was not RECOMMENDED is shown as "unverified model", even if the level
-- changes later.
alter table triage_result add column model_level varchar(12);
