-- Only Ktor may set transaction-local context. Never grant this role to API callers.
REVOKE ALL ON SCHEMA mobile FROM PUBLIC;
REVOKE ALL ON ALL TABLES IN SCHEMA mobile FROM PUBLIC;
REVOKE EXECUTE ON ALL FUNCTIONS IN SCHEMA mobile FROM PUBLIC;
GRANT USAGE ON SCHEMA mobile TO rtiqa_runtime;
DO $$
DECLARE t record;
BEGIN
 FOR t IN SELECT tablename FROM pg_tables WHERE schemaname='mobile' LOOP
   EXECUTE format('ALTER TABLE mobile.%I ENABLE ROW LEVEL SECURITY',t.tablename);
 END LOOP;
END $$;

CREATE FUNCTION actor() RETURNS uuid LANGUAGE sql STABLE PARALLEL SAFE
AS $$SELECT nullif(current_setting('app.current_user_id',true),'')::uuid$$;
CREATE FUNCTION tenant() RETURNS uuid LANGUAGE sql STABLE PARALLEL SAFE
AS $$SELECT nullif(current_setting('app.current_tenant_id',true),'')::uuid$$;
CREATE FUNCTION member_role() RETURNS text LANGUAGE sql STABLE
SET search_path = pg_catalog,mobile,pg_temp AS $$
 SELECT m.role FROM organization_members m JOIN organizations o ON m.organization_id=o.id
 WHERE m.user_id=actor() AND m.organization_id=tenant() AND o.status='ACTIVE' AND m.status='ACTIVE'
$$;
CREATE FUNCTION can_grade(c uuid) RETURNS boolean LANGUAGE sql STABLE
SET search_path = pg_catalog,mobile,pg_temp AS $$
 SELECT member_role() IN ('ORG_ADMIN','PRINCIPAL','VICE_PRINCIPAL')
 OR (member_role()='TEACHER' AND EXISTS(SELECT FROM class_teachers
     WHERE teacher_id=actor() AND class_id=c AND organization_id=tenant()))
$$;
REVOKE EXECUTE ON ALL FUNCTIONS IN SCHEMA mobile FROM PUBLIC;
GRANT EXECUTE ON FUNCTION actor(),tenant(),member_role(),can_grade(uuid) TO rtiqa_runtime;

GRANT SELECT ON organizations, organization_members, profiles, user_child_safety,
 courses, lessons, enrollments, progress_records, learning_paths, learning_path_courses,
 course_bookmarks, user_learning_resume, skills_mastery, course_translations, lesson_translations,
 academic_classes,class_students,class_teachers,gradebook_assessments,gradebook_scores,
 tournaments,tournament_stages,tournament_participants TO rtiqa_runtime;
GRANT INSERT(id,email,name), UPDATE(email) ON profiles TO rtiqa_runtime;
GRANT INSERT(user_id) ON user_child_safety TO rtiqa_runtime;
GRANT INSERT ON courses,lessons,course_bookmarks,progress_records,user_learning_resume TO rtiqa_runtime;
GRANT DELETE ON course_bookmarks TO rtiqa_runtime;
GRANT UPDATE(last_lesson_id,last_position_seconds,updated_at) ON user_learning_resume TO rtiqa_runtime;
GRANT UPDATE(completed,score,updated_at) ON progress_records TO rtiqa_runtime;
GRANT UPDATE(completed_lessons,progress_percent,completed_at,last_accessed_at,status) ON enrollments TO rtiqa_runtime;

CREATE POLICY own_active ON organization_members FOR SELECT TO rtiqa_runtime
 USING (user_id=(SELECT actor()) AND status='ACTIVE');
CREATE POLICY joined ON organizations FOR SELECT TO rtiqa_runtime
 USING (status='ACTIVE' AND id IN (SELECT organization_id FROM organization_members WHERE user_id=(SELECT actor())));
CREATE POLICY assigned ON class_teachers FOR SELECT TO rtiqa_runtime
 USING (organization_id=(SELECT tenant()) AND teacher_id=(SELECT actor()) AND (SELECT member_role())='TEACHER');
CREATE POLICY staff ON academic_classes FOR SELECT TO rtiqa_runtime
 USING (organization_id=(SELECT tenant()) AND can_grade(id));
CREATE POLICY roster ON class_students FOR SELECT TO rtiqa_runtime
 USING (organization_id=(SELECT tenant()) AND can_grade(class_id));
CREATE POLICY assignments ON gradebook_assessments FOR SELECT TO rtiqa_runtime
 USING (class_id IN (SELECT id FROM academic_classes));
CREATE POLICY grades ON gradebook_scores FOR SELECT TO rtiqa_runtime
 USING (class_id IN (SELECT id FROM academic_classes));

CREATE POLICY personal ON profiles TO rtiqa_runtime USING (id=(SELECT actor())) WITH CHECK (id=(SELECT actor()));
-- Owner projection. Explicit checks are required here because the owner bypasses RLS.
CREATE VIEW roster_names WITH (security_barrier=true) AS
 SELECT p.id,p.name FROM mobile.profiles p
 WHERE EXISTS (SELECT FROM mobile.class_students cs
   WHERE cs.student_id=p.id AND cs.organization_id=mobile.tenant()
   AND mobile.can_grade(cs.class_id));
GRANT SELECT ON roster_names TO rtiqa_runtime;
CREATE POLICY safety ON user_child_safety TO rtiqa_runtime USING (user_id=(SELECT actor()));
CREATE POLICY personal_skills ON skills_mastery FOR SELECT TO rtiqa_runtime USING (user_id=(SELECT actor()));

CREATE POLICY catalog ON courses FOR SELECT TO rtiqa_runtime
 USING (organization_id=(SELECT tenant()) AND (SELECT member_role()) IS NOT NULL AND content_status='PUBLISHED');
CREATE POLICY author ON courses FOR INSERT TO rtiqa_runtime
 WITH CHECK (organization_id=(SELECT tenant()) AND (SELECT member_role()) IN ('TEACHER','ORG_ADMIN','PRINCIPAL'));
CREATE POLICY lessons_read ON lessons FOR SELECT TO rtiqa_runtime USING (course_id IN (SELECT id FROM courses));
CREATE POLICY lessons_author ON lessons FOR INSERT TO rtiqa_runtime
 WITH CHECK (course_id IN (SELECT id FROM courses) AND (SELECT member_role()) IN ('TEACHER','ORG_ADMIN','PRINCIPAL'));
CREATE POLICY paths ON learning_paths FOR SELECT TO rtiqa_runtime
 USING (organization_id=(SELECT tenant()) AND (SELECT member_role()) IS NOT NULL AND status='PUBLISHED');
CREATE POLICY path_items ON learning_path_courses FOR SELECT TO rtiqa_runtime
 USING (path_id IN (SELECT id FROM learning_paths) AND course_id IN (SELECT id FROM courses));
CREATE POLICY course_i18n ON course_translations FOR SELECT TO rtiqa_runtime USING (course_id IN (SELECT id FROM courses));
CREATE POLICY lesson_i18n ON lesson_translations FOR SELECT TO rtiqa_runtime USING (lesson_id IN (SELECT id FROM lessons));
CREATE POLICY bookmark ON course_bookmarks TO rtiqa_runtime
 USING (user_id=(SELECT actor()) AND course_id IN (SELECT id FROM courses));
CREATE POLICY resume ON user_learning_resume TO rtiqa_runtime
 USING (user_id=(SELECT actor()) AND course_id IN (SELECT id FROM courses));
CREATE POLICY enroll ON enrollments TO rtiqa_runtime
 USING (user_id=(SELECT actor()) AND course_id IN (SELECT id FROM courses) AND status IN ('completed','enrolled'));
CREATE POLICY progress ON progress_records TO rtiqa_runtime
 USING (user_id=(SELECT actor()) AND lesson_id IN
  (SELECT l.id FROM lessons l JOIN enrollments e ON e.course_id=l.course_id WHERE e.user_id=(SELECT actor())));

-- Public competition catalogue only. No cross-organization results or unverified consent.
CREATE POLICY catalog ON tournaments FOR SELECT TO rtiqa_runtime USING (scope='GLOBAL' AND status<>'DRAFT');
CREATE POLICY stages ON tournament_stages FOR SELECT TO rtiqa_runtime USING (tournament_id IN (SELECT id FROM tournaments));
CREATE POLICY questions ON tournament_questions FOR SELECT TO rtiqa_runtime
 USING (tournament_id IN (SELECT id FROM tournaments WHERE status='ACTIVE' AND now() BETWEEN start_time AND end_time));
CREATE POLICY participant ON tournament_participants FOR SELECT TO rtiqa_runtime
 USING (user_id=(SELECT actor()) AND tournament_id IN (SELECT id FROM tournaments));
GRANT SELECT(id,tournament_id,question_index,prompt_ar,prompt_en,options_ar,options_en,points)
 ON tournament_questions TO rtiqa_runtime;
GRANT SELECT(version) ON schema_history TO rtiqa_runtime;
CREATE POLICY schema_ready ON schema_history FOR SELECT TO rtiqa_runtime USING (true);
