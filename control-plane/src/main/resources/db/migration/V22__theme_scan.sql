-- Theme scans (roadmap B7): the client chooses what to look for, a whole
-- list (OWASP Top 10, OWASP Top 10 for LLM Applications, OWASP API Security
-- Top 10, CWE Top 25) or one item of it. The lists are data files in the
-- application (resources/themes), not tables: they change with a new edition.

-- What the scan looked for: "owasp-top10-2025" or "owasp-top10-2025/A05";
-- null: everything.
alter table scan add column theme varchar(80);

-- What the scanner says the finding is, from the tags of its rule:
-- "CWE-89 OWASP-A05:2025 KIND-dependency …", separated by spaces.
alter table finding add column classes varchar(500) not null default '';

-- The items of the scan's list (or of the OWASP Top 10 when the scan has no
-- theme) that the finding belongs to, between spaces: " A05 A01 ". Kept at
-- import time so a report can be filtered by item with one query.
alter table finding add column theme_items varchar(200) not null default '';
