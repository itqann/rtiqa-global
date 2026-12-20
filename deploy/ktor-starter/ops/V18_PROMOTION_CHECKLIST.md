# V18 Promotion & AI Tutor Activation Checklist

## 1. Current Verified State (No Production Impact)
- `src/main/resources/db/release.txt` is **promoted to `V1–V18`** (18 migrations; `V1–V17` untouched).
- `V18__global_curriculum_hierarchy_and_authoring.sql` passed real **PostgreSQL 17.12** operational verification (`ci-postgres.sh`: upgrade, rollback, idempotent replay, RLS, GRANTs, `suspended` self-reinstate block, `dropped` rejoin, composite FK `fk_lessons_unit_same_course`, `ON DELETE SET NULL (unit_id)`, `pg_dump`/`pg_restore`, and encrypted backup drill).
- Production Supabase / Cloud Run have **NOT** been modified (`check_api.py` keeps `V17` default until staging/production upgrade, use `--expect-v18` after upgrading).
- Server-side AI Tutor (`POST /api/v1/ai/generate`) remains **disabled by default** (`ENABLE_SERVER_AI_TUTOR=false` → `403 AI_TUTOR_DISABLED`, zero spend).

## 2. CI PostgreSQL 17 Verification Command
Run on a disposable PostgreSQL 17 CI runner (never production):
```bash
env -u K_SERVICE -u KTOR_ENV bash deploy/ktor-starter/ops/ci-postgres.sh \
  bash ./gradlew -p deploy/ktor-starter build installDist postgresIntegrationTest --stacktrace
```
Note: In Cloud Run containers (where `K_SERVICE` is present), unset `K_SERVICE` / `KTOR_ENV` for disposable local PostgreSQL tests so `GlobalProject.production` TLS enforcement remains strict in production.

## 3. Staging / Production Rollout (Requires Explicit Approval)
1. Apply `V18` via approved release runner (`ops/migrate.py` / `ops/cloud.py` with baseline `18`).
2. Verify upgraded staging endpoint with `python3 deploy/ktor-starter/ops/check_api.py --expect-v18`.
3. Update `official_release()` default only after production Cloud Run is upgraded to `V18`.

## 4. Optional Cloud AI Tutor Activation (Requires Explicit Cost Approval)
Configure in Cloud Run Secrets / env vars only when ready:
- `ENABLE_SERVER_AI_TUTOR=true`
- `GEMINI_API_KEY=<server-only secret>`
- `GEMINI_MODEL=<supported Gemini model id>`
- Scalable quota & capacity tuning (configurable without code changes):
  - `AI_QUOTA_USER_MINUTE_DEFAULT` (alias `AI_TUTOR_PER_MINUTE_LIMIT`, default `5`)
  - `AI_QUOTA_USER_DAILY_DEFAULT` (alias `AI_TUTOR_DAILY_LIMIT`, default `20`)
  - `AI_QUOTA_ORG_DAILY_DEFAULT` (default `500` per institution/day)
  - `AI_QUOTA_ORG_OVERRIDES` (comma-separated `"orgUuid:orgDaily:userPerMin,..."`)
  - `AI_QUOTA_GLOBAL_MINUTE_DEFAULT` (default `120` requests/min globally)
  - `AI_QUOTA_GLOBAL_DAILY_DEFAULT` (alias `AI_TUTOR_GLOBAL_DAILY_LIMIT`, default `500`)
  - `AI_TUTOR_MAX_OUTPUT_TOKENS` (default `700`, range `128..1024`; minor tiers capped tighter on server)
- Multi-instance horizontal scaling: plug a shared Redis/PostgreSQL implementation into `AiQuotaStore` (current default `IN_MEMORY_CONFIGURABLE` is per-instance).
