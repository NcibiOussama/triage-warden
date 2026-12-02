-- Runs after every migration (a Flyway callback, not a versioned migration:
-- it runs each time, so a new table gets its grants, and the password can
-- change without touching the history).
--
-- The application connects as this limited user: not a superuser, cannot
-- bypass row-level security, owns no table, and has no right on the
-- migration history. Migrations run as the owner of the database.
do $$
begin
    if not exists (select from pg_roles where rolname = '${appuser}') then
        execute format('create role %I login password %L nosuperuser nocreatedb nocreaterole nobypassrls',
                       '${appuser}', '${apppassword}');
    else
        execute format('alter role %I login password %L nosuperuser nocreatedb nocreaterole nobypassrls',
                       '${appuser}', '${apppassword}');
    end if;
end $$;

grant usage on schema public to "${appuser}";
grant select, insert, update, delete on all tables in schema public to "${appuser}";
grant usage, select on all sequences in schema public to "${appuser}";
revoke all on flyway_schema_history from "${appuser}";

-- The audit trail is append-only: the application may add and read, never
-- change, delete or empty it (see V9__audit_event.sql).
revoke update, delete, truncate on audit_event from "${appuser}";
