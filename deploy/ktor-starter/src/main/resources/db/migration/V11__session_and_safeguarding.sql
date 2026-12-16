-- Supabase owns auth. Return a boolean for the transaction actor only.
CREATE FUNCTION live_session(sid uuid) RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog,pg_temp AS $$
 SELECT EXISTS (SELECT FROM auth.sessions s JOIN auth.users u ON u.id=s.user_id
   WHERE s.id=sid AND s.user_id=mobile.actor() AND u.email_confirmed_at IS NOT NULL
   AND (u.banned_until IS NULL OR u.banned_until<=now())
   AND (s.not_after IS NULL OR s.not_after>now()))
$$;
REVOKE ALL ON FUNCTION live_session(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION live_session(uuid) TO rtiqa_runtime;

-- A reviewer records an opaque reference to externally verified evidence, never identity documents.
CREATE TABLE safety_reviews (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 subject_id uuid NOT NULL REFERENCES profiles ON DELETE CASCADE,
 kind text NOT NULL CHECK (kind IN ('ADULT','GUARDIAN')),
 guardian_id uuid REFERENCES profiles ON DELETE CASCADE,
 evidence_ref uuid NOT NULL UNIQUE,
 policy_version text NOT NULL CHECK (length(btrim(policy_version)) BETWEEN 1 AND 64),
 reviewed_by name NOT NULL DEFAULT session_user,
 reviewed_at timestamptz NOT NULL DEFAULT now(),
 expires_at timestamptz NOT NULL, revoked_at timestamptz,
 CHECK (expires_at>reviewed_at AND expires_at<=reviewed_at+interval '1 year'),
 CHECK ((kind='GUARDIAN')=(guardian_id IS NOT NULL)), CHECK (guardian_id<>subject_id)
);
CREATE UNIQUE INDEX one_current_review ON safety_reviews(subject_id) WHERE revoked_at IS NULL;
CREATE INDEX guardian_reviews ON safety_reviews(guardian_id);
ALTER TABLE safety_reviews ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON safety_reviews FROM PUBLIC,rtiqa_runtime;
CREATE FUNCTION clearance() RETURNS text LANGUAGE sql STABLE SECURITY DEFINER
SET search_path=pg_catalog,pg_temp AS $$
 SELECT r.kind FROM mobile.safety_reviews r WHERE r.subject_id=mobile.actor()
 AND r.revoked_at IS NULL AND r.reviewed_at<=now() AND r.expires_at>now()
 AND (r.kind='ADULT' OR EXISTS (SELECT FROM mobile.safety_reviews g
 WHERE g.subject_id=r.guardian_id AND g.kind='ADULT' AND g.revoked_at IS NULL
 AND g.reviewed_at<=now() AND g.expires_at>now()))
$$;
REVOKE ALL ON FUNCTION clearance() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION clearance() TO rtiqa_runtime;
-- Derive flags on every read so expiry and withdrawal are immediate.
ALTER TABLE user_child_safety DROP COLUMN parent_consent_verified, DROP COLUMN is_child_mode;
CREATE VIEW effective_safety WITH (security_invoker=true) AS
 SELECT user_id, clearance() IS DISTINCT FROM 'ADULT' AS is_child_mode,
 clearance() IS NOT DISTINCT FROM 'GUARDIAN' AS parent_consent_verified,
 max_daily_minutes, CASE WHEN clearance()='ADULT' THEN content_filter_level ELSE 'STRICT' END AS content_filter_level
 FROM user_child_safety;
GRANT SELECT ON effective_safety TO rtiqa_runtime;
CREATE OR REPLACE FUNCTION member_role() RETURNS text LANGUAGE sql STABLE
SET search_path=pg_catalog,mobile,pg_temp AS $$
 SELECT m.role FROM organization_members m JOIN organizations o ON m.organization_id=o.id
 WHERE m.user_id=actor() AND m.organization_id=tenant() AND o.status='ACTIVE' AND m.status='ACTIVE'
 AND (clearance()='ADULT' OR (clearance()='GUARDIAN' AND m.role='STUDENT'))
$$;
ALTER TABLE courses ADD child_reviewed_at timestamptz;
ALTER TABLE lessons ADD child_reviewed_at timestamptz;
ALTER TABLE learning_paths ADD child_reviewed_at timestamptz;
REVOKE INSERT ON courses, lessons FROM rtiqa_runtime;
GRANT INSERT(id,organization_id,title,description,category,level,duration_minutes,icon_url,created_at) ON courses TO rtiqa_runtime;
GRANT INSERT(id,course_id,title,content,module_order,audio_url,estimated_minutes,created_at) ON lessons TO rtiqa_runtime;
CREATE POLICY reviewed_courses ON courses AS RESTRICTIVE FOR SELECT TO rtiqa_runtime
 USING ((SELECT clearance())='ADULT' OR child_reviewed_at<=now());
CREATE POLICY reviewed_lessons ON lessons AS RESTRICTIVE FOR SELECT TO rtiqa_runtime
 USING ((SELECT clearance())='ADULT' OR child_reviewed_at<=now());
CREATE POLICY reviewed_paths ON learning_paths AS RESTRICTIVE FOR SELECT TO rtiqa_runtime
 USING ((SELECT clearance())='ADULT' OR child_reviewed_at<=now());
CREATE POLICY safe_skills ON skills_mastery AS RESTRICTIVE FOR SELECT TO rtiqa_runtime
 USING ((SELECT clearance()) IS NOT NULL);
CREATE POLICY safe_competitions ON tournaments AS RESTRICTIVE FOR SELECT TO rtiqa_runtime
 USING ((SELECT clearance())='ADULT' OR (age_group='ALL' AND NOT requires_parent_consent));
CREATE POLICY safe_questions ON tournament_questions AS RESTRICTIVE FOR SELECT TO rtiqa_runtime
 USING ((SELECT clearance()) IS NOT NULL);
