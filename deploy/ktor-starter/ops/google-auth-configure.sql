-- Run only with explicit project approval after checking OAuth clients, package
-- and certificate fingerprints and installing the Auth hook. IDs are public.
INSERT INTO rtiqa_google_auth.configuration(singleton,web_client_id,android_client_ids)
VALUES(true, :'web_client_id', string_to_array(:'android_client_ids', ','))
ON CONFLICT (singleton) DO UPDATE
SET web_client_id=excluded.web_client_id, android_client_ids=excluded.android_client_ids,
    hook_observed_at=NULL
WHERE (configuration.web_client_id,configuration.android_client_ids)
    IS DISTINCT FROM (excluded.web_client_id,excluded.android_client_ids);
