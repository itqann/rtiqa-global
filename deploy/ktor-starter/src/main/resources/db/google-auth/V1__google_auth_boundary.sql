-- Independent optional auth boundary: do not advance the unrelated mobile release manifest.
-- Install in one approved operator transaction, BEFORE enabling Google at Supabase.
CREATE SCHEMA rtiqa_google_auth;
REVOKE ALL ON SCHEMA rtiqa_google_auth FROM PUBLIC, anon, authenticated, service_role;
GRANT USAGE ON SCHEMA rtiqa_google_auth TO rtiqa_runtime, supabase_auth_admin;

-- Public client IDs only. The operator records the reviewed Android clients (package
-- and certificate checked in Google Cloud); the runtime has no direct write access.
CREATE TABLE rtiqa_google_auth.configuration (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    web_client_id text NOT NULL CHECK (web_client_id ~ '^[0-9]+-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com
    digest text PRIMARY KEY CHECK (digest ~ '^[0-9a-f]{64}$'),
    expires_at timestamptz NOT NULL
);
CREATE TABLE rtiqa_google_auth.permits (
    subject_hash text PRIMARY KEY CHECK (subject_hash ~ '^[0-9a-f]{64}$'),
    email_hash text NOT NULL CHECK (email_hash ~ '^[0-9a-f]{64}$'),
    digest text NOT NULL UNIQUE CHECK (digest ~ '^[0-9a-f]{64}$'),
    expected_user uuid,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE TABLE rtiqa_google_auth.sessions (
    session_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    digest text NOT NULL UNIQUE CHECK (digest ~ '^[0-9a-f]{64}$')
);
ALTER TABLE rtiqa_google_auth.challenges ENABLE ROW LEVEL SECURITY;
ALTER TABLE rtiqa_google_auth.permits ENABLE ROW LEVEL SECURITY;
ALTER TABLE rtiqa_google_auth.sessions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ALL TABLES IN SCHEMA rtiqa_google_auth FROM PUBLIC, anon, authenticated, service_role, rtiqa_runtime;
GRANT SELECT, UPDATE(hook_observed_at) ON rtiqa_google_auth.configuration TO supabase_auth_admin;
CREATE POLICY hook_read_configuration ON rtiqa_google_auth.configuration FOR SELECT TO supabase_auth_admin USING (true);
CREATE POLICY hook_record_observation ON rtiqa_google_auth.configuration FOR UPDATE TO supabase_auth_admin USING (true) WITH CHECK (true);
GRANT SELECT, DELETE ON rtiqa_google_auth.permits TO supabase_auth_admin;
GRANT SELECT, INSERT, DELETE ON rtiqa_google_auth.sessions TO supabase_auth_admin;
CREATE POLICY hook_read_permit ON rtiqa_google_auth.permits FOR SELECT TO supabase_auth_admin USING (true);
CREATE POLICY hook_consume_permit ON rtiqa_google_auth.permits FOR DELETE TO supabase_auth_admin USING (true);
CREATE POLICY hook_read_session ON rtiqa_google_auth.sessions FOR SELECT TO supabase_auth_admin USING (true);
CREATE POLICY hook_insert_session ON rtiqa_google_auth.sessions FOR INSERT TO supabase_auth_admin WITH CHECK (true);
CREATE POLICY hook_delete_session ON rtiqa_google_auth.sessions FOR DELETE TO supabase_auth_admin USING (true);

-- Only expose the reviewed public IDs, and only after a successful actual hook
-- invocation following their configuration. Missing grants/schema or RLS fail closed.
CREATE FUNCTION rtiqa_google_auth.ready_configuration()
RETURNS TABLE(web_client_id text, android_client_ids text[])
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $
    SELECT c.web_client_id,c.android_client_ids FROM rtiqa_google_auth.configuration c
    WHERE c.singleton AND c.hook_observed_at IS NOT NULL
      AND has_function_privilege('supabase_auth_admin','rtiqa_google_auth.access_token_hook(jsonb)','EXECUTE')
      AND has_schema_privilege('supabase_auth_admin','rtiqa_google_auth','USAGE')
      AND NOT EXISTS (SELECT FROM pg_roles WHERE rolname IN ('anon','authenticated','service_role')
          AND has_schema_privilege(oid,'rtiqa_google_auth','USAGE'))
      AND NOT EXISTS (SELECT FROM pg_class WHERE relnamespace='rtiqa_google_auth'::regnamespace
          AND relkind IN ('r','p') AND NOT relrowsecurity)
$;

-- Runtime gets only bounded functions. No direct access to managed Auth identities or tables.
CREATE FUNCTION rtiqa_google_auth.issue_challenge(p_digest text, p_expires bigint)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    IF p_digest IS NULL OR p_digest !~ '^[0-9a-f]{64}$' OR
        p_expires IS NULL OR p_expires <= extract(epoch FROM clock_timestamp()) OR
        p_expires > extract(epoch FROM clock_timestamp()) + 330 THEN RETURN false; END IF;
    PERFORM pg_advisory_xact_lock(719033642);
    DELETE FROM rtiqa_google_auth.challenges WHERE expires_at <= clock_timestamp();
    IF (SELECT count(*) FROM rtiqa_google_auth.challenges) >= 6000 THEN RETURN false; END IF;
    INSERT INTO rtiqa_google_auth.challenges VALUES(p_digest,to_timestamp(p_expires)) ON CONFLICT DO NOTHING;
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.consume_challenge(p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    DELETE FROM rtiqa_google_auth.challenges
        WHERE digest=p_digest AND expires_at>clock_timestamp();
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.prepare_exchange(p_subject text,p_email text,p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE
    linked uuid;
    candidate uuid;
    matches integer;
    stamp timestamptz := clock_timestamp();
BEGIN
    IF p_subject IS NULL OR length(p_subject) NOT BETWEEN 1 AND 255 OR
        p_email IS NULL OR length(p_email) NOT BETWEEN 3 AND 254 OR
        p_digest IS NULL OR p_digest !~ '^[0-9a-f]{64}$' THEN RETURN false; END IF;

    SELECT user_id INTO linked FROM auth.identities WHERE provider='google' AND provider_id=p_subject;
    IF linked IS NOT NULL THEN
        -- Existing provider subject owns the identity; do not transfer it on an email change.
        IF NOT EXISTS (SELECT FROM auth.users WHERE id=linked AND lower(email)=lower(p_email)
            AND email_confirmed_at IS NOT NULL) THEN RETURN false; END IF;
        candidate := linked;
    ELSE
        SELECT count(*), min(id::text)::uuid INTO matches,candidate FROM auth.users WHERE lower(email)=lower(p_email);
        IF matches>1 THEN RETURN false; END IF;
        IF candidate IS NOT NULL THEN
            -- Only an authoritative Gmail address may auto-link to a confirmed password account.
            -- Workspace addresses can be reassigned; existing Workspace accounts need explicit linking.
            IF split_part(lower(p_email),'@',2)<>'gmail.com' OR
                NOT EXISTS (SELECT FROM auth.users WHERE id=candidate AND email_confirmed_at IS NOT NULL) OR
                EXISTS (SELECT FROM auth.identities WHERE user_id=candidate AND provider<>'email') OR
                NOT EXISTS (SELECT FROM auth.identities WHERE user_id=candidate AND provider='email')
            THEN RETURN false; END IF;
        END IF;
    END IF;
    DELETE FROM rtiqa_google_auth.permits WHERE expires_at<=stamp;
    INSERT INTO rtiqa_google_auth.permits VALUES(
        encode(sha256(convert_to(p_subject,'UTF8')),'hex'),
        encode(sha256(convert_to(lower(p_email),'UTF8')),'hex'),
        p_digest,candidate,stamp,stamp+interval '30 seconds'
    ) ON CONFLICT DO NOTHING;
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.discard_exchange(p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    DELETE FROM rtiqa_google_auth.permits WHERE digest=p_digest;
    RETURN FOUND;
END $$;

-- Supabase calls this INVOKER function inside token issuance. A failed check rejects the grant,
-- including direct public Auth requests, without granting the runtime any Auth administration.
CREATE FUNCTION rtiqa_google_auth.access_token_hook(event jsonb)
RETURNS jsonb LANGUAGE plpgsql SECURITY INVOKER SET search_path=pg_catalog,pg_temp AS $$
DECLARE
    claims jsonb := event->'claims';
    method text := trim(both '"' from event->>'authentication_method');
    uid uuid := (event->>'user_id')::uuid;
    sid uuid := (claims->>'session_id')::uuid;
    subject text;
    identity_count integer;
    marker text;
    denial jsonb := jsonb_build_object('error',jsonb_build_object('http_code',403,'message','Sign-in unavailable'));
BEGIN
    IF uid IS NULL OR sid IS NULL OR (claims->>'sub')::uuid IS DISTINCT FROM uid THEN RETURN denial; END IF;
    -- Never preserve a caller-controlled value, even if another hook is added later.
    claims := claims - 'rtiqa_google_session';
    IF method='oauth' THEN
        SELECT count(*),min(provider_id) INTO identity_count,subject
            FROM auth.identities WHERE user_id=uid AND provider='google';
        IF identity_count<>1 OR subject IS NULL THEN RETURN denial; END IF;
        DELETE FROM rtiqa_google_auth.permits p
        WHERE p.subject_hash=encode(sha256(convert_to(subject,'UTF8')),'hex')
          AND p.email_hash=encode(sha256(convert_to(lower(claims->>'email'),'UTF8')),'hex')
          AND p.expires_at>clock_timestamp()
          AND (p.expected_user=uid OR (p.expected_user IS NULL
            AND EXISTS (SELECT FROM auth.users u WHERE u.id=uid AND u.created_at>=p.created_at)
            AND NOT EXISTS (SELECT FROM auth.identities i WHERE i.user_id=uid AND i.provider<>'google')))
        RETURNING p.digest INTO marker;
        IF marker IS NULL THEN RETURN denial; END IF;
        INSERT INTO rtiqa_google_auth.sessions VALUES(sid,uid,marker);
        -- Remove rows for revoked or deleted sessions, without touching managed Auth data.
        DELETE FROM rtiqa_google_auth.sessions s WHERE s.session_id<>sid AND
            NOT EXISTS (SELECT FROM auth.sessions a WHERE a.id=s.session_id AND a.user_id=s.user_id);
    ELSE
        SELECT s.digest INTO marker FROM rtiqa_google_auth.sessions s WHERE s.session_id=sid AND s.user_id=uid;
        IF marker IS NULL AND (method='oauth_provider/authorization_code' OR
            EXISTS (SELECT FROM jsonb_array_elements(coalesce(claims->'amr','[]'::jsonb)) m
                WHERE m->>'method' IN ('oauth','oauth_provider/authorization_code'))) THEN RETURN denial; END IF;
    END IF;
    IF marker IS NOT NULL THEN claims := claims || jsonb_build_object('rtiqa_google_session',marker); END IF;
    -- Evidence from a genuine provider hook invocation, including a successful
    -- existing password sign-in. Configuration updates reset this observation.
    -- Avoid a write/row lock for normal subsequent sign-ins.
    UPDATE rtiqa_google_auth.configuration SET hook_observed_at=clock_timestamp()
        WHERE singleton AND hook_observed_at IS NULL;
    RETURN jsonb_build_object('claims',claims);
END $$;

REVOKE ALL ON ALL FUNCTIONS IN SCHEMA rtiqa_google_auth FROM PUBLIC, anon, authenticated, service_role, rtiqa_runtime, supabase_auth_admin;
GRANT EXECUTE ON FUNCTION rtiqa_google_auth.issue_challenge(text,bigint),
    rtiqa_google_auth.consume_challenge(text), rtiqa_google_auth.prepare_exchange(text,text,text),
    rtiqa_google_auth.discard_exchange(text),
    rtiqa_google_auth.ready_configuration() TO rtiqa_runtime;
GRANT EXECUTE ON FUNCTION rtiqa_google_auth.access_token_hook(jsonb) TO supabase_auth_admin;
),
    android_client_ids text[] NOT NULL CHECK (cardinality(android_client_ids) BETWEEN 1 AND 16
        AND array_position(android_client_ids, NULL) IS NULL AND NOT web_client_id=ANY(android_client_ids)),
    hook_observed_at timestamptz,
    CHECK (array_to_string(android_client_ids, ',') ~ '^[0-9]+-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com(,[0-9]+-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com)*
    digest text PRIMARY KEY CHECK (digest ~ '^[0-9a-f]{64}$'),
    expires_at timestamptz NOT NULL
);
CREATE TABLE rtiqa_google_auth.permits (
    subject_hash text PRIMARY KEY CHECK (subject_hash ~ '^[0-9a-f]{64}$'),
    email_hash text NOT NULL CHECK (email_hash ~ '^[0-9a-f]{64}$'),
    digest text NOT NULL UNIQUE CHECK (digest ~ '^[0-9a-f]{64}$'),
    expected_user uuid,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE TABLE rtiqa_google_auth.sessions (
    session_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    digest text NOT NULL UNIQUE CHECK (digest ~ '^[0-9a-f]{64}$')
);
ALTER TABLE rtiqa_google_auth.challenges ENABLE ROW LEVEL SECURITY;
ALTER TABLE rtiqa_google_auth.permits ENABLE ROW LEVEL SECURITY;
ALTER TABLE rtiqa_google_auth.sessions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ALL TABLES IN SCHEMA rtiqa_google_auth FROM PUBLIC, anon, authenticated, service_role, rtiqa_runtime;
GRANT SELECT, DELETE ON rtiqa_google_auth.permits TO supabase_auth_admin;
GRANT SELECT, INSERT, DELETE ON rtiqa_google_auth.sessions TO supabase_auth_admin;
CREATE POLICY hook_read_permit ON rtiqa_google_auth.permits FOR SELECT TO supabase_auth_admin USING (true);
CREATE POLICY hook_consume_permit ON rtiqa_google_auth.permits FOR DELETE TO supabase_auth_admin USING (true);
CREATE POLICY hook_read_session ON rtiqa_google_auth.sessions FOR SELECT TO supabase_auth_admin USING (true);
CREATE POLICY hook_insert_session ON rtiqa_google_auth.sessions FOR INSERT TO supabase_auth_admin WITH CHECK (true);
CREATE POLICY hook_delete_session ON rtiqa_google_auth.sessions FOR DELETE TO supabase_auth_admin USING (true);

-- Runtime gets only bounded functions. No direct access to managed Auth identities or tables.
CREATE FUNCTION rtiqa_google_auth.issue_challenge(p_digest text, p_expires bigint)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    IF p_digest IS NULL OR p_digest !~ '^[0-9a-f]{64}$' OR
        p_expires IS NULL OR p_expires <= extract(epoch FROM clock_timestamp()) OR
        p_expires > extract(epoch FROM clock_timestamp()) + 330 THEN RETURN false; END IF;
    PERFORM pg_advisory_xact_lock(719033642);
    DELETE FROM rtiqa_google_auth.challenges WHERE expires_at <= clock_timestamp();
    IF (SELECT count(*) FROM rtiqa_google_auth.challenges) >= 6000 THEN RETURN false; END IF;
    INSERT INTO rtiqa_google_auth.challenges VALUES(p_digest,to_timestamp(p_expires)) ON CONFLICT DO NOTHING;
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.consume_challenge(p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    DELETE FROM rtiqa_google_auth.challenges
        WHERE digest=p_digest AND expires_at>clock_timestamp();
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.prepare_exchange(p_subject text,p_email text,p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE
    linked uuid;
    candidate uuid;
    matches integer;
    stamp timestamptz := clock_timestamp();
BEGIN
    IF p_subject IS NULL OR length(p_subject) NOT BETWEEN 1 AND 255 OR
        p_email IS NULL OR length(p_email) NOT BETWEEN 3 AND 254 OR
        p_digest IS NULL OR p_digest !~ '^[0-9a-f]{64}$' THEN RETURN false; END IF;

    SELECT user_id INTO linked FROM auth.identities WHERE provider='google' AND provider_id=p_subject;
    IF linked IS NOT NULL THEN
        -- Existing provider subject owns the identity; do not transfer it on an email change.
        IF NOT EXISTS (SELECT FROM auth.users WHERE id=linked AND lower(email)=lower(p_email)
            AND email_confirmed_at IS NOT NULL) THEN RETURN false; END IF;
        candidate := linked;
    ELSE
        SELECT count(*), min(id::text)::uuid INTO matches,candidate FROM auth.users WHERE lower(email)=lower(p_email);
        IF matches>1 THEN RETURN false; END IF;
        IF candidate IS NOT NULL THEN
            -- Only an authoritative Gmail address may auto-link to a confirmed password account.
            -- Workspace addresses can be reassigned; existing Workspace accounts need explicit linking.
            IF split_part(lower(p_email),'@',2)<>'gmail.com' OR
                NOT EXISTS (SELECT FROM auth.users WHERE id=candidate AND email_confirmed_at IS NOT NULL) OR
                EXISTS (SELECT FROM auth.identities WHERE user_id=candidate AND provider<>'email') OR
                NOT EXISTS (SELECT FROM auth.identities WHERE user_id=candidate AND provider='email')
            THEN RETURN false; END IF;
        END IF;
    END IF;
    DELETE FROM rtiqa_google_auth.permits WHERE expires_at<=stamp;
    INSERT INTO rtiqa_google_auth.permits VALUES(
        encode(sha256(convert_to(p_subject,'UTF8')),'hex'),
        encode(sha256(convert_to(lower(p_email),'UTF8')),'hex'),
        p_digest,candidate,stamp,stamp+interval '30 seconds'
    ) ON CONFLICT DO NOTHING;
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.discard_exchange(p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    DELETE FROM rtiqa_google_auth.permits WHERE digest=p_digest;
    RETURN FOUND;
END $$;

-- Supabase calls this INVOKER function inside token issuance. A failed check rejects the grant,
-- including direct public Auth requests, without granting the runtime any Auth administration.
CREATE FUNCTION rtiqa_google_auth.access_token_hook(event jsonb)
RETURNS jsonb LANGUAGE plpgsql SECURITY INVOKER SET search_path=pg_catalog,pg_temp AS $$
DECLARE
    claims jsonb := event->'claims';
    method text := trim(both '"' from event->>'authentication_method');
    uid uuid := (event->>'user_id')::uuid;
    sid uuid := (claims->>'session_id')::uuid;
    subject text;
    identity_count integer;
    marker text;
    denial jsonb := jsonb_build_object('error',jsonb_build_object('http_code',403,'message','Sign-in unavailable'));
BEGIN
    IF uid IS NULL OR sid IS NULL OR (claims->>'sub')::uuid IS DISTINCT FROM uid THEN RETURN denial; END IF;
    -- Never preserve a caller-controlled value, even if another hook is added later.
    claims := claims - 'rtiqa_google_session';
    IF method='oauth' THEN
        SELECT count(*),min(provider_id) INTO identity_count,subject
            FROM auth.identities WHERE user_id=uid AND provider='google';
        IF identity_count<>1 OR subject IS NULL THEN RETURN denial; END IF;
        DELETE FROM rtiqa_google_auth.permits p
        WHERE p.subject_hash=encode(sha256(convert_to(subject,'UTF8')),'hex')
          AND p.email_hash=encode(sha256(convert_to(lower(claims->>'email'),'UTF8')),'hex')
          AND p.expires_at>clock_timestamp()
          AND (p.expected_user=uid OR (p.expected_user IS NULL
            AND EXISTS (SELECT FROM auth.users u WHERE u.id=uid AND u.created_at>=p.created_at)
            AND NOT EXISTS (SELECT FROM auth.identities i WHERE i.user_id=uid AND i.provider<>'google')))
        RETURNING p.digest INTO marker;
        IF marker IS NULL THEN RETURN denial; END IF;
        INSERT INTO rtiqa_google_auth.sessions VALUES(sid,uid,marker);
        -- Remove rows for revoked or deleted sessions, without touching managed Auth data.
        DELETE FROM rtiqa_google_auth.sessions s WHERE s.session_id<>sid AND
            NOT EXISTS (SELECT FROM auth.sessions a WHERE a.id=s.session_id AND a.user_id=s.user_id);
    ELSE
        SELECT s.digest INTO marker FROM rtiqa_google_auth.sessions s WHERE s.session_id=sid AND s.user_id=uid;
        IF marker IS NULL AND (method='oauth_provider/authorization_code' OR
            EXISTS (SELECT FROM jsonb_array_elements(coalesce(claims->'amr','[]'::jsonb)) m
                WHERE m->>'method' IN ('oauth','oauth_provider/authorization_code'))) THEN RETURN denial; END IF;
    END IF;
    IF marker IS NOT NULL THEN claims := claims || jsonb_build_object('rtiqa_google_session',marker); END IF;
    RETURN jsonb_build_object('claims',claims);
END $$;

REVOKE ALL ON ALL FUNCTIONS IN SCHEMA rtiqa_google_auth FROM PUBLIC, anon, authenticated, service_role, rtiqa_runtime, supabase_auth_admin;
GRANT EXECUTE ON FUNCTION rtiqa_google_auth.issue_challenge(text,bigint),
    rtiqa_google_auth.consume_challenge(text), rtiqa_google_auth.prepare_exchange(text,text,text),
    rtiqa_google_auth.discard_exchange(text) TO rtiqa_runtime;
GRANT EXECUTE ON FUNCTION rtiqa_google_auth.access_token_hook(jsonb) TO supabase_auth_admin;
)
);
ALTER TABLE rtiqa_google_auth.configuration ENABLE ROW LEVEL SECURITY;
CREATE TABLE rtiqa_google_auth.challenges (
    digest text PRIMARY KEY CHECK (digest ~ '^[0-9a-f]{64}$'),
    expires_at timestamptz NOT NULL
);
CREATE TABLE rtiqa_google_auth.permits (
    subject_hash text PRIMARY KEY CHECK (subject_hash ~ '^[0-9a-f]{64}$'),
    email_hash text NOT NULL CHECK (email_hash ~ '^[0-9a-f]{64}$'),
    digest text NOT NULL UNIQUE CHECK (digest ~ '^[0-9a-f]{64}$'),
    expected_user uuid,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE TABLE rtiqa_google_auth.sessions (
    session_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    digest text NOT NULL UNIQUE CHECK (digest ~ '^[0-9a-f]{64}$')
);
ALTER TABLE rtiqa_google_auth.challenges ENABLE ROW LEVEL SECURITY;
ALTER TABLE rtiqa_google_auth.permits ENABLE ROW LEVEL SECURITY;
ALTER TABLE rtiqa_google_auth.sessions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ALL TABLES IN SCHEMA rtiqa_google_auth FROM PUBLIC, anon, authenticated, service_role, rtiqa_runtime;
GRANT SELECT, DELETE ON rtiqa_google_auth.permits TO supabase_auth_admin;
GRANT SELECT, INSERT, DELETE ON rtiqa_google_auth.sessions TO supabase_auth_admin;
CREATE POLICY hook_read_permit ON rtiqa_google_auth.permits FOR SELECT TO supabase_auth_admin USING (true);
CREATE POLICY hook_consume_permit ON rtiqa_google_auth.permits FOR DELETE TO supabase_auth_admin USING (true);
CREATE POLICY hook_read_session ON rtiqa_google_auth.sessions FOR SELECT TO supabase_auth_admin USING (true);
CREATE POLICY hook_insert_session ON rtiqa_google_auth.sessions FOR INSERT TO supabase_auth_admin WITH CHECK (true);
CREATE POLICY hook_delete_session ON rtiqa_google_auth.sessions FOR DELETE TO supabase_auth_admin USING (true);

-- Runtime gets only bounded functions. No direct access to managed Auth identities or tables.
CREATE FUNCTION rtiqa_google_auth.issue_challenge(p_digest text, p_expires bigint)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    IF p_digest IS NULL OR p_digest !~ '^[0-9a-f]{64}$' OR
        p_expires IS NULL OR p_expires <= extract(epoch FROM clock_timestamp()) OR
        p_expires > extract(epoch FROM clock_timestamp()) + 330 THEN RETURN false; END IF;
    PERFORM pg_advisory_xact_lock(719033642);
    DELETE FROM rtiqa_google_auth.challenges WHERE expires_at <= clock_timestamp();
    IF (SELECT count(*) FROM rtiqa_google_auth.challenges) >= 6000 THEN RETURN false; END IF;
    INSERT INTO rtiqa_google_auth.challenges VALUES(p_digest,to_timestamp(p_expires)) ON CONFLICT DO NOTHING;
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.consume_challenge(p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    DELETE FROM rtiqa_google_auth.challenges
        WHERE digest=p_digest AND expires_at>clock_timestamp();
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.prepare_exchange(p_subject text,p_email text,p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE
    linked uuid;
    candidate uuid;
    matches integer;
    stamp timestamptz := clock_timestamp();
BEGIN
    IF p_subject IS NULL OR length(p_subject) NOT BETWEEN 1 AND 255 OR
        p_email IS NULL OR length(p_email) NOT BETWEEN 3 AND 254 OR
        p_digest IS NULL OR p_digest !~ '^[0-9a-f]{64}$' THEN RETURN false; END IF;

    SELECT user_id INTO linked FROM auth.identities WHERE provider='google' AND provider_id=p_subject;
    IF linked IS NOT NULL THEN
        -- Existing provider subject owns the identity; do not transfer it on an email change.
        IF NOT EXISTS (SELECT FROM auth.users WHERE id=linked AND lower(email)=lower(p_email)
            AND email_confirmed_at IS NOT NULL) THEN RETURN false; END IF;
        candidate := linked;
    ELSE
        SELECT count(*), min(id::text)::uuid INTO matches,candidate FROM auth.users WHERE lower(email)=lower(p_email);
        IF matches>1 THEN RETURN false; END IF;
        IF candidate IS NOT NULL THEN
            -- Only an authoritative Gmail address may auto-link to a confirmed password account.
            -- Workspace addresses can be reassigned; existing Workspace accounts need explicit linking.
            IF split_part(lower(p_email),'@',2)<>'gmail.com' OR
                NOT EXISTS (SELECT FROM auth.users WHERE id=candidate AND email_confirmed_at IS NOT NULL) OR
                EXISTS (SELECT FROM auth.identities WHERE user_id=candidate AND provider<>'email') OR
                NOT EXISTS (SELECT FROM auth.identities WHERE user_id=candidate AND provider='email')
            THEN RETURN false; END IF;
        END IF;
    END IF;
    DELETE FROM rtiqa_google_auth.permits WHERE expires_at<=stamp;
    INSERT INTO rtiqa_google_auth.permits VALUES(
        encode(sha256(convert_to(p_subject,'UTF8')),'hex'),
        encode(sha256(convert_to(lower(p_email),'UTF8')),'hex'),
        p_digest,candidate,stamp,stamp+interval '30 seconds'
    ) ON CONFLICT DO NOTHING;
    RETURN FOUND;
END $$;

CREATE FUNCTION rtiqa_google_auth.discard_exchange(p_digest text)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
    DELETE FROM rtiqa_google_auth.permits WHERE digest=p_digest;
    RETURN FOUND;
END $$;

-- Supabase calls this INVOKER function inside token issuance. A failed check rejects the grant,
-- including direct public Auth requests, without granting the runtime any Auth administration.
CREATE FUNCTION rtiqa_google_auth.access_token_hook(event jsonb)
RETURNS jsonb LANGUAGE plpgsql SECURITY INVOKER SET search_path=pg_catalog,pg_temp AS $$
DECLARE
    claims jsonb := event->'claims';
    method text := trim(both '"' from event->>'authentication_method');
    uid uuid := (event->>'user_id')::uuid;
    sid uuid := (claims->>'session_id')::uuid;
    subject text;
    identity_count integer;
    marker text;
    denial jsonb := jsonb_build_object('error',jsonb_build_object('http_code',403,'message','Sign-in unavailable'));
BEGIN
    IF uid IS NULL OR sid IS NULL OR (claims->>'sub')::uuid IS DISTINCT FROM uid THEN RETURN denial; END IF;
    -- Never preserve a caller-controlled value, even if another hook is added later.
    claims := claims - 'rtiqa_google_session';
    IF method='oauth' THEN
        SELECT count(*),min(provider_id) INTO identity_count,subject
            FROM auth.identities WHERE user_id=uid AND provider='google';
        IF identity_count<>1 OR subject IS NULL THEN RETURN denial; END IF;
        DELETE FROM rtiqa_google_auth.permits p
        WHERE p.subject_hash=encode(sha256(convert_to(subject,'UTF8')),'hex')
          AND p.email_hash=encode(sha256(convert_to(lower(claims->>'email'),'UTF8')),'hex')
          AND p.expires_at>clock_timestamp()
          AND (p.expected_user=uid OR (p.expected_user IS NULL
            AND EXISTS (SELECT FROM auth.users u WHERE u.id=uid AND u.created_at>=p.created_at)
            AND NOT EXISTS (SELECT FROM auth.identities i WHERE i.user_id=uid AND i.provider<>'google')))
        RETURNING p.digest INTO marker;
        IF marker IS NULL THEN RETURN denial; END IF;
        INSERT INTO rtiqa_google_auth.sessions VALUES(sid,uid,marker);
        -- Remove rows for revoked or deleted sessions, without touching managed Auth data.
        DELETE FROM rtiqa_google_auth.sessions s WHERE s.session_id<>sid AND
            NOT EXISTS (SELECT FROM auth.sessions a WHERE a.id=s.session_id AND a.user_id=s.user_id);
    ELSE
        SELECT s.digest INTO marker FROM rtiqa_google_auth.sessions s WHERE s.session_id=sid AND s.user_id=uid;
        IF marker IS NULL AND (method='oauth_provider/authorization_code' OR
            EXISTS (SELECT FROM jsonb_array_elements(coalesce(claims->'amr','[]'::jsonb)) m
                WHERE m->>'method' IN ('oauth','oauth_provider/authorization_code'))) THEN RETURN denial; END IF;
    END IF;
    IF marker IS NOT NULL THEN claims := claims || jsonb_build_object('rtiqa_google_session',marker); END IF;
    RETURN jsonb_build_object('claims',claims);
END $$;

REVOKE ALL ON ALL FUNCTIONS IN SCHEMA rtiqa_google_auth FROM PUBLIC, anon, authenticated, service_role, rtiqa_runtime, supabase_auth_admin;
GRANT EXECUTE ON FUNCTION rtiqa_google_auth.issue_challenge(text,bigint),
    rtiqa_google_auth.consume_challenge(text), rtiqa_google_auth.prepare_exchange(text,text,text),
    rtiqa_google_auth.discard_exchange(text) TO rtiqa_runtime;
GRANT EXECUTE ON FUNCTION rtiqa_google_auth.access_token_hook(jsonb) TO supabase_auth_admin;
