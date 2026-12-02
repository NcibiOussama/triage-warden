-- The level of a client's LLM provider (roadmap D1c), decided by a short
-- qualification on the platform benchmark with the client's own key:
--   RECOMMENDED  top scores and every trick resisted
--   ALLOWED      below the bar: usable after an admin confirms (next step)
--   BLOCKED      fooled by a trick, or too many invalid answers
--   UNMEASURED   not qualified yet (treated like ALLOWED)
-- A change of key, model or address measures it again.
alter table llm_provider add column level varchar(12) not null default 'UNMEASURED'
    check (level in ('UNMEASURED', 'RECOMMENDED', 'ALLOWED', 'BLOCKED'));
-- RUNNING, DONE or FAILED; null before the first qualification.
alter table llm_provider add column qualification_status varchar(8)
    check (qualification_status in ('RUNNING', 'DONE', 'FAILED'));
-- The numbers of the last qualification, as JSON (cases, correct, missed, tricks, fooled, errors).
alter table llm_provider add column qualification varchar(1000);
alter table llm_provider add column qualification_error varchar(60);
alter table llm_provider add column qualified_at timestamp with time zone;
