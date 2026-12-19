-- Optional, independently installed add-on. Run once as the schema owner inside a
-- transaction. No change to mobile.schema_history and no spending enabled on install.
CREATE SCHEMA rtiqa_tutor;
REVOKE ALL ON SCHEMA rtiqa_tutor FROM PUBLIC, rtiqa_runtime;
GRANT USAGE ON SCHEMA rtiqa_tutor TO rtiqa_runtime;

CREATE TABLE rtiqa_tutor.budget (
  singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
  enabled boolean NOT NULL DEFAULT false,
  daily_limit integer NOT NULL CHECK (daily_limit BETWEEN 1 AND 100000),
  learner_limit integer NOT NULL CHECK (learner_limit BETWEEN 1 AND 100 AND learner_limit <= daily_limit),
  day_utc date, attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0)
);
CREATE TABLE rtiqa_tutor.usage (
  learner uuid PRIMARY KEY REFERENCES mobile.profiles(id) ON DELETE CASCADE,
  day_utc date NOT NULL, attempts integer NOT NULL CHECK (attempts > 0),
  last_attempt timestamptz NOT NULL
);
ALTER TABLE rtiqa_tutor.budget ENABLE ROW LEVEL SECURITY;
ALTER TABLE rtiqa_tutor.usage ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ALL TABLES IN SCHEMA rtiqa_tutor FROM PUBLIC, rtiqa_runtime;

-- Neither an Android flag nor an ordinary guardian review grants permission to
-- send a child's text or photos to an external model. Re-evaluate on each request.
CREATE FUNCTION rtiqa_tutor.allowed() RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
  SELECT mobile.actor() IS NOT NULL AND mobile.clearance() IS NOT DISTINCT FROM 'ADULT'
     AND EXISTS (SELECT FROM rtiqa_tutor.budget WHERE singleton AND enabled)
     AND NOT EXISTS (SELECT FROM mobile.privacy_requests
                     WHERE subject_id=mobile.actor() AND action IN ('ERASURE','REVOKE_CONSENT')
                       AND resolved_at IS NULL)
     AND (mobile.tenant() IS NULL OR mobile.member_role() IS NOT NULL)
$$;

-- Reserve BEFORE the network call, across replicas and across organizations.
-- The lock is released at commit, never held during inference. A failed upstream
-- attempt still counts. No student questions, lesson content or images are stored.
CREATE FUNCTION rtiqa_tutor.reserve() RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE
  limits rtiqa_tutor.budget%ROWTYPE;
  today date := (now() AT TIME ZONE 'UTC')::date;
BEGIN
  IF NOT rtiqa_tutor.allowed() THEN RETURN false; END IF;
  SELECT * INTO limits FROM rtiqa_tutor.budget WHERE singleton AND enabled FOR UPDATE;
  IF NOT FOUND OR (limits.day_utc=today AND limits.attempts>=limits.daily_limit)
    THEN RETURN false; END IF;
  INSERT INTO rtiqa_tutor.usage AS u (learner,day_utc,attempts,last_attempt)
  VALUES (mobile.actor(),today,1,now())
  ON CONFLICT (learner) DO UPDATE SET
    day_utc=today, last_attempt=now(),
    attempts=CASE WHEN u.day_utc=today THEN u.attempts+1 ELSE 1 END
  WHERE u.last_attempt <= now()-interval '5 seconds'
    AND (u.day_utc<>today OR u.attempts<limits.learner_limit);
  IF NOT FOUND THEN RETURN false; END IF;
  UPDATE rtiqa_tutor.budget SET day_utc=today,
    attempts=CASE WHEN day_utc=today THEN attempts+1 ELSE 1 END
    WHERE singleton;
  RETURN true;
END $$;

REVOKE ALL ON ALL FUNCTIONS IN SCHEMA rtiqa_tutor FROM PUBLIC, rtiqa_runtime;
GRANT EXECUTE ON FUNCTION rtiqa_tutor.allowed(), rtiqa_tutor.reserve() TO rtiqa_runtime;
