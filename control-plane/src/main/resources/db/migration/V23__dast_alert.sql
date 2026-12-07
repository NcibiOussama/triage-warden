-- DAST reports (roadmap B8): a ZAP alert has no file and no line, but the
-- request the scanner sent and what it saw in the answer. The texts come
-- from the client's application (addresses, attacks, parts of answers), so
-- they are encrypted with the organisation's key, like the code snippets.
-- Only the method stays readable: it is one short word.
alter table finding add column web_method varchar(10);
alter table finding add column web_url text;
alter table finding add column web_param text;
alter table finding add column web_attack text;
alter table finding add column web_evidence text;
