"""Render a transactional psql plan to stdout. No network access or credentials."""
import hashlib
import re
from pathlib import Path

base = Path(__file__).resolve().parents[1] / 'src/main/resources/db/migration'
# No environment or CLI switch can select an unapproved migration.
release = (base.parent / "release.txt").read_text(encoding="utf-8").splitlines()
if len(release) not in (14, 15, 16, 17, 18, 19):
    raise SystemExit("Unsupported release manifest")
files = []
for n, name in enumerate(release, 1):
    if not re.fullmatch(fr"V{n}__[a-z0-9_]+[.]sql", name) or not (base / name).is_file():
        raise SystemExit("Unexpected migration name or missing version")
    files.append(base / name)

print(r"""
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='5s';
SET LOCAL statement_timeout='90s';
SELECT pg_advisory_xact_lock(719033641);
DO $guard$
BEGIN
 IF current_setting('server_version_num')::int < 170000 OR to_regclass('auth.users') IS NULL
 THEN RAISE EXCEPTION 'Expected PostgreSQL 17+ with Auth'; END IF;
 IF to_regnamespace('mobile') IS NULL THEN
   IF EXISTS (SELECT FROM pg_roles WHERE rolname='rtiqa_runtime')
      OR EXISTS (SELECT FROM pg_tables WHERE schemaname='public')
   THEN RAISE EXCEPTION 'Expected an empty independent project'; END IF;
   CREATE ROLE rtiqa_runtime LOGIN NOINHERIT NOCREATEDB NOCREATEROLE NOBYPASSRLS CONNECTION LIMIT 16;
   CREATE SCHEMA mobile;
   CREATE TABLE mobile.schema_history (
      version integer PRIMARY KEY, filename text NOT NULL, sha256 text NOT NULL,
      applied_at timestamptz NOT NULL DEFAULT now()
   );
 END IF;
 IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='rtiqa_runtime' AND NOT
   (rolsuper OR rolcreatedb OR rolcreaterole OR rolbypassrls OR rolreplication))
 THEN RAISE EXCEPTION 'Unsafe or missing runtime role'; END IF;
END $guard$;
REVOKE ALL ON SCHEMA mobile FROM PUBLIC;
SET LOCAL search_path=mobile,pg_catalog,pg_temp;
CREATE TEMP TABLE expected(version integer PRIMARY KEY,filename text,sha256 text) ON COMMIT DROP;
""")
for n,f in enumerate(files,1):
    digest = hashlib.sha256(f.read_bytes()).hexdigest()
    print(f"INSERT INTO pg_temp.expected VALUES({n},'{f.name}','{digest}');")
print("""
DO $guard$
BEGIN
 IF EXISTS (SELECT version,filename,sha256 FROM mobile.schema_history EXCEPT
            SELECT * FROM pg_temp.expected)
    OR (SELECT count(*)<>coalesce(max(version),0) FROM mobile.schema_history)
 THEN RAISE EXCEPTION 'Migration history mismatch'; END IF;
END $guard$;
""")
for n, f in enumerate(files,1):
    print(fr"SELECT NOT EXISTS(SELECT FROM mobile.schema_history WHERE version={n}) AS apply \gset")
    print(r"\if :apply")
    print(f.read_text(encoding='utf-8'))
    print(f"INSERT INTO mobile.schema_history(version,filename,sha256) SELECT * FROM pg_temp.expected WHERE version={n};")
    print(r"\endif")
print("""
DO $guard$
BEGIN
 IF EXISTS (SELECT FROM pg_class WHERE relnamespace='mobile'::regnamespace AND relkind IN ('r','p') AND NOT relrowsecurity)
 OR EXISTS (SELECT * FROM pg_temp.expected EXCEPT SELECT version,filename,sha256 FROM mobile.schema_history)
 OR has_schema_privilege('rtiqa_runtime','mobile','CREATE')
 OR EXISTS (SELECT FROM pg_roles WHERE rolname IN ('anon','authenticated','service_role')
            AND has_schema_privilege(oid,'mobile','USAGE'))
 THEN RAISE EXCEPTION 'Mobile boundary invalid'; END IF;
END $guard$;
COMMIT;
""")
