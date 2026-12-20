# Rtiqa Global — official direct Android distribution

The only public product in this release channel is the verified production APK.
Existing rtiqa.com, platform.rtiqa.com, Vercel projects, database, Cloud Run origin,
and other games are unchanged. Never upload repository archives, JARs, AABs,
signing files or staging/debug APKs to the public distribution bucket. Do not use public GitHub releases as a CDN.

## One-time owner provisioning (not performed by this change)

1. Restore itqann/rtiqa-global to Private. Check historical secret exposure and
   rotate any secret that was ever exposed; do not store a key in Git.
2. In the existing Cloudflare account, confirm R2 Standard billing/allowances
   and enable a dedicated bucket named rtiqa-global-downloads. No other service
   or files may use this bucket. Configure its custom domain download.rtiqa.com.
   Keep r2.dev disabled; do not modify apex, platform, mail or other DNS records.
   Do not upload any APK manually. Public access is only for this distribution bucket.
3. Add a Cloudflare redirect rule scoped to exact hostname download.rtiqa.com
   and exact pathname /, returning 302 to
   https://download.rtiqa.com/rtiqa-global.apk. Add an exact-host, exact-path
   cache bypass rule for /rtiqa-global.apk; the versioned paths can be cached.
   Confirm the TLS certificate and redirects without an APK. Do not expose a
   test artifact. R2 supports a 10 GB-month Standard free storage allowance and
   no internet egress fees, but request/storage usage above the allowance is billed.
4. Create a bucket-scoped R2 Object Read & Write API token; restrict it to this
   bucket, and store its S3 access key and secret directly in GitHub environment
   secrets, not chat, files, source or repository-wide secrets.
5. Set up the GitHub environment android-production-release with main-only
   deployment branch restrictions; require independent owner approval and
   disable bypass where available. Confirm the GitHub plan supports environment
   protection and the private repository's required CI/CodeQL checks. If these
   controls are unavailable, keep release disabled and resolve with the owner
   before proceeding; do not silently weaken the controls.
6. Environment secrets: R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY, STORE_PASSWORD,
   KEY_PASSWORD, KEY_ALIAS, ANDROID_KEYSTORE_BASE64. Environment variables:
   RTIQA_R2_ACCOUNT_ID, RTIQA_APP_SIGNING_CERT_SHA256, RTIQA_RELEASE_ENABLED
   (initially false). Verify that no repository or organization variable of the
   same name enables the release unintentionally.
7. Use the existing permanent application signing key if one exists. Otherwise
   the owner creates it outside temporary workspaces and keeps encrypted offline
   copies, with separately protected passwords. Pin its public SHA-256
   fingerprint. The old RTIQA_UPLOAD_CERT_SHA256 name is passed only to the
   existing verifier; the direct channel MUST use the app signing key, not a
   separate Play upload key. Register its certificate with the existing Google
   sign-in configuration where necessary and test the signed build privately.
   When joining Play App Signing, provide this same app signing key to Google
   and use a separate Play upload key. Maintain the same application ID
   com.aistudio.rtiqa.edu and increasing versionCode across both channels.
   Also complete any applicable Android developer verification/package registration
   requirements for direct distribution.

## Release procedure

- Merge this PR only after review and explicit approval. Ordinary pushes/tags
  never publish. Development and existing CI remain independent of signing.
- Ensure the chosen main commit has passed existing main push CI and CodeQL;
  check real device workflows including installation/update and Google sign-in
  with the intended certificate, and confirm the backend is production-ready.
  Record the owner's approval of the exact SHA and version before dispatch.
- Only the owner-approved release operator enables the environment and manually
  dispatches RTIQA Official Android Release from main, entering stable version
  name, strictly increasing versionCode, and PREPARE for private package delivery
  or PUBLISH for public APK distribution. Use the protected
  environment approval for each release. A public repository, stale commit,
  missing checks, disabled release or missing signing credentials must fail.
- Build and reuse existing APK/AAB certificate and alignment checks; verify the
  manifest and embedded production origin. Verified APK and AAB are retained
  for seven days as a private GitHub Actions artifact for the owner. PREPARE
  never writes to R2 or publishes to Google Play. Only PUBLISH uploads the APK
  to R2. Keep the AAB private and use the approved Play upload signing identity.
- The script uses S3 conditional writes. It never overwrites an immutable
  releases/<versionCode>/rtiqa-global.apk object with different bytes. The
  permanent rtiqa-global.apk object updates atomically only after verifying
  the versioned upload. It rejects downgrades, signer changes and reuse of
  version codes for different content. Verify the public SHA-256 and no-store
  header. The workflow summary is private.
- Public URL: https://download.rtiqa.com/ (302 to /rtiqa-global.apk).
  Downloads require no GitHub login and work after the repository is private.
- If publication fails before the latest-object update, the previous link remains
  unchanged. If the public check fails after the update, the new signed object
  may already be live: inspect DNS/cache and object state; do not assume a failed
  job means nothing was published. Never roll users back to a lower versionCode;
  ship an approved corrective build with a higher versionCode. Stop distribution
  if necessary with the owner. Retry same version only with identical bytes;
  if rebuilding yields different bytes, choose a new approved versionCode.
- Monitor storage and request usage in Cloudflare. Delete superseded immutable
  releases only under an explicit retention policy and never remove the current
  official binary. No new Vercel service, database or compute instance is needed.
