-- A platform admin can suspend an organisation: its members can still sign
-- in and see that it is suspended, but every other API call is refused.
alter table organisation add column suspended_at timestamp with time zone;
