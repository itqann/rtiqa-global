-- Requests are receipts only. No account administration privilege is granted to Ktor.
CREATE TABLE privacy_requests (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 subject_id uuid NOT NULL REFERENCES profiles ON DELETE CASCADE,
 action text NOT NULL CHECK (action IN ('EXPORT','ERASURE','REVOKE_CONSENT')),
 requested_at timestamptz NOT NULL DEFAULT now(),
 resolved_at timestamptz, resolution text CHECK (resolution IN ('FULFILLED','REFUSED','CANCELLED')),
 CHECK ((resolved_at IS NULL)=(resolution IS NULL)),
 CHECK (resolved_at>=requested_at)
);
CREATE UNIQUE INDEX pending_privacy ON privacy_requests(subject_id,action) WHERE resolved_at IS NULL;
CREATE INDEX privacy_queue ON privacy_requests(requested_at) WHERE resolved_at IS NULL;
ALTER TABLE privacy_requests ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON privacy_requests FROM PUBLIC;
GRANT SELECT, INSERT(subject_id,action) ON privacy_requests TO rtiqa_runtime;
CREATE POLICY my_requests ON privacy_requests TO rtiqa_runtime
 USING (subject_id=(SELECT actor())) WITH CHECK (subject_id=(SELECT actor()));
CREATE FUNCTION withdraw_on_request() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER
SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 IF NEW.action='REVOKE_CONSENT' THEN
   UPDATE mobile.safety_reviews SET revoked_at=now() WHERE revoked_at IS NULL
     AND kind='GUARDIAN' AND NEW.subject_id IN (subject_id,guardian_id);
 END IF;
 RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION withdraw_on_request() FROM PUBLIC;
CREATE TRIGGER withdraw BEFORE INSERT ON privacy_requests
 FOR EACH ROW EXECUTE FUNCTION withdraw_on_request();

-- Count distinct UTC minutes with authorized learning requests, never idle screen time.
CREATE TABLE learning_usage (
 subject_id uuid PRIMARY KEY REFERENCES profiles ON DELETE CASCADE,
 last_minute timestamptz NOT NULL, active_minutes int NOT NULL CHECK(active_minutes>0)
);
ALTER TABLE learning_usage ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON learning_usage FROM PUBLIC,rtiqa_runtime;
CREATE FUNCTION allow_learning() RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER
SET search_path=pg_catalog,pg_temp AS $$
DECLARE
 at_minute timestamptz := date_trunc('minute',now());
 quota integer;
 decision text := mobile.clearance();
BEGIN
 IF decision='ADULT' THEN RETURN true; END IF;
 IF decision IS DISTINCT FROM 'GUARDIAN' THEN RETURN false; END IF;
 SELECT max_daily_minutes INTO quota FROM mobile.user_child_safety WHERE user_id=mobile.actor();
 IF quota IS NULL THEN RETURN false; END IF;
 IF EXISTS(SELECT FROM mobile.learning_usage WHERE subject_id=mobile.actor() AND last_minute=at_minute AND active_minutes<=quota) THEN RETURN true; END IF;
 INSERT INTO mobile.learning_usage AS usage(subject_id,last_minute,active_minutes)
 VALUES(mobile.actor(),at_minute,1)
 ON CONFLICT(subject_id) DO UPDATE SET last_minute=at_minute,
 active_minutes=CASE WHEN date_trunc('day',usage.last_minute,'UTC')<>date_trunc('day',at_minute,'UTC') THEN 1
                    WHEN usage.last_minute=at_minute THEN usage.active_minutes ELSE usage.active_minutes+1 END
 WHERE date_trunc('day',usage.last_minute,'UTC')<>date_trunc('day',at_minute,'UTC')
 OR usage.active_minutes<quota OR (usage.active_minutes=quota AND usage.last_minute=at_minute);
 RETURN FOUND;
END $$;
REVOKE ALL ON FUNCTION allow_learning() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION allow_learning() TO rtiqa_runtime;
