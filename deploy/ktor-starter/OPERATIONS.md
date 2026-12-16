# Rtiqa Global deployment

Run from the repository root. Use the existing Cloud Run service and its runtime identity in the project named in cloudbuild.yaml. Keep the Android database and Supabase Auth tenant independent of the platform.

## Verify the existing connection

1. Inspect the current trigger in its actual region, including global. Verify its deployment identity, branch, approvals, exclusions, and cloudbuild.yaml path. Check the GitHub App grant for itqann/rtiqa-global. For a second-generation connection use the existing linked repository resource.
2. Run `python3 scripts/retarget-cloud-build.py REGION TRIGGER_ID` with `--repository RESOURCE_NAME` for a second-generation trigger. Check the preview before repeating with `--apply`. The script updates the existing trigger and reads it back. It preserves the disabled state. Verify the old repository no longer starts builds.
3. Before a production build, verify that the pinned Secret Manager versions are enabled and accessible to the runtime identity. Keep credentials out of build arguments. DATABASE_URL accepts a JDBC or PostgreSQL URL without embedded credentials. Use a TLS endpoint reachable from Cloud Run, preferably with sslmode=verify-full and the matching trust root. For a transaction pooler disable server prepared statements with prepareThreshold=0.
4. Check the database and Auth project match. Require an isolated schema on the search path, excluded from public PostgREST access. Check privileges before applying any missing migrations. V1–V7 reference auth.users and V5 contains tournament seed data. Never run this chain against the platform public schema. Compare any applied V7 checksum before changing it. No automatic migration runs on startup.
5. Require Supabase asymmetric signing (ES256 or RS256). Verify a real account, its profile and active organization membership. Sign-in returns the earliest active membership as the initial tenant. Protected routes recheck membership. Verify the Cloud Run ingress permits the mobile client and that protected endpoints reject invalid tokens. Keep IAM unchanged until reviewed.

## Local verification

Use a disposable localhost PostgreSQL service with the credentials in the CI workflow for the integration suite only.

```sh
bash gradlew -p deploy/ktor-starter test postgresIntegrationTest installDist
docker build -f deploy/ktor-starter/Dockerfile -t global-ktor:verify deploy/ktor-starter/build/install/ktor-starter
```

Start the image with runtime variables from cloudbuild.yaml, mapping PORT to localhost port 19090. Use a second isolated database with the application schema. Check /health returns 200 and fails with 503 for an incomplete schema. Run the Android contract test against the mapped service.

```sh
RTIQA_TEST_KTOR=1 bash gradlew :core-network:testDebugUnitTest --rerun-tasks
```

## Mobile release

After the revision passes the startup probe, verify the deployed HTTPS origin, login, authenticated read, account isolation, persistence and logout. Set RTIQA_API_ORIGIN to the verified origin in the GitHub repository variables. The release workflow uses existing signing secrets. Debug builds without a configured origin use a reserved invalid hostname and cannot reach production. Do not distribute those builds.

Roll back by routing traffic to the last verified revision and restoring the previous trigger filters if needed. Keep previous secret versions enabled until rollback is no longer needed.
