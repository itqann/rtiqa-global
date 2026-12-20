-- Disposable CI database only. No data survives the transaction.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL app.release = :'release';
SET LOCAL search_path=mobile,pg_catalog,pg_temp;
DO $$
BEGIN
 IF current_database() <> 'foundation' OR EXISTS (SELECT FROM tournaments WHERE slug <> 'logic-cup' OR status <> 'DRAFT')
    OR EXISTS (SELECT FROM profiles) OR (SELECT array_agg(version ORDER BY version) FROM schema_history) IS DISTINCT FROM
       ARRAY(SELECT generate_series(1, current_setting('app.release')::integer))
 THEN RAISE EXCEPTION 'Expected clean local fixture'; END IF;
END $$;
INSERT INTO auth.users(id) VALUES
 ('00000000-0000-4000-8000-000000000001'),
 ('00000000-0000-4000-8000-000000000002'),
 ('00000000-0000-4000-8000-000000000003');
INSERT INTO profiles(id,email,name) SELECT id,id::text||'@example.invalid','Test' FROM auth.users;
INSERT INTO organizations(id,name,slug) VALUES
 ('10000000-0000-4000-8000-000000000001','A','a'),
 ('10000000-0000-4000-8000-000000000002','B','b');
INSERT INTO organization_members(organization_id,user_id,role) VALUES
 ('10000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-000000000001','STUDENT'),
 ('10000000-0000-4000-8000-000000000002','00000000-0000-4000-8000-000000000002','STUDENT'),
 ('10000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-000000000003','TEACHER');
INSERT INTO courses(id,organization_id,title) SELECT id,id,slug FROM organizations;
INSERT INTO enrollments(organization_id,user_id,course_id) SELECT organization_id,user_id,organization_id FROM organization_members WHERE role='STUDENT';
INSERT INTO lessons(id,course_id,title,module_order) SELECT id,id,title,1 FROM courses;
INSERT INTO course_translations(course_id,locale,title) SELECT id,'fr','Cours' FROM courses;
INSERT INTO skills_mastery(user_id,skill_code,skill_name_ar,skill_name_en) SELECT id,'add','جمع','Add' FROM profiles;
INSERT INTO skills_mastery_translations(parent_id,locale,skill_name) SELECT id,'fr','Addition' FROM skills_mastery;
INSERT INTO academic_classes(id,organization_id,name) SELECT id,id,name FROM organizations;
INSERT INTO class_students(organization_id,class_id,student_id)
 SELECT organization_id,organization_id,user_id FROM organization_members WHERE role='STUDENT';
INSERT INTO class_teachers(organization_id,class_id,teacher_id)
 SELECT organization_id,organization_id,user_id FROM organization_members WHERE role='TEACHER';
INSERT INTO gradebook_assessments(id,class_id,title,max_score) SELECT id,id,name,10 FROM academic_classes;
DO $$
BEGIN
 BEGIN
  INSERT INTO gradebook_scores(class_id,assessment_id,student_id,score) SELECT class_id,class_id,student_id,11 FROM class_students;
  RAISE EXCEPTION 'Grade above maximum accepted';
 EXCEPTION WHEN check_violation THEN NULL; END;
 BEGIN
  INSERT INTO class_students(organization_id,class_id,student_id)
   VALUES ('10000000-0000-4000-8000-000000000001','10000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-000000000002');
  RAISE EXCEPTION 'Foreign membership accepted';
 EXCEPTION WHEN foreign_key_violation THEN NULL; END;
END $$;
SET LOCAL ROLE rtiqa_runtime;
SET LOCAL app.current_user_id='00000000-0000-4000-8000-000000000001';
SET LOCAL app.current_tenant_id='10000000-0000-4000-8000-000000000001';
SET LOCAL app.locale='fr-CA';
DO $$ BEGIN
 IF member_role() IS NOT NULL OR EXISTS(SELECT FROM courses) OR live_session(actor())
 THEN RAISE EXCEPTION 'Unverified account or missing session accepted'; END IF;
END $$;
RESET ROLE;
INSERT INTO auth.sessions(id,user_id) VALUES(actor(),actor());
INSERT INTO user_child_safety(user_id) SELECT id FROM profiles;
INSERT INTO safety_reviews(subject_id,kind,evidence_ref,policy_version,expires_at)
 SELECT id,'ADULT',gen_random_uuid(),'v1',now()+interval '1 day' FROM profiles WHERE id<>actor();
INSERT INTO safety_reviews(subject_id,guardian_id,kind,evidence_ref,policy_version,expires_at)
 VALUES(actor(),'00000000-0000-4000-8000-000000000002','GUARDIAN',gen_random_uuid(),'v1',now()+interval '1 day');
SET LOCAL ROLE rtiqa_runtime;
DO $$ BEGIN
 IF NOT live_session(actor()) OR NOT (SELECT parent_consent_verified FROM effective_safety)
 OR EXISTS(SELECT FROM courses) THEN RAISE EXCEPTION 'Unsafe content visible or missing consent'; END IF;
END $$;
RESET ROLE;
UPDATE courses SET child_reviewed_at=now();
UPDATE lessons SET child_reviewed_at=now();
SET LOCAL ROLE rtiqa_runtime;
DO $$
BEGIN
 IF (SELECT count(*) FROM profiles)<>1 OR (SELECT count(*) FROM courses)<>1
 OR EXISTS(SELECT FROM roster_names) OR EXISTS(SELECT FROM class_students) OR (SELECT title FROM localized_courses) IS DISTINCT FROM 'Cours'
 OR (SELECT count(*) FROM localized_lessons)<>1 OR member_role() IS DISTINCT FROM 'STUDENT'
 OR (SELECT skill_name_en FROM localized_skills_mastery) IS DISTINCT FROM 'Addition'
 OR EXISTS(SELECT FROM localized_tournaments) OR EXISTS(SELECT FROM localized_learning_paths)
 THEN RAISE EXCEPTION 'Student visibility or localization incorrect'; END IF;
 IF current_setting('app.release')::int < 19 THEN
  IF EXISTS(SELECT FROM localized_tournament_questions) THEN RAISE EXCEPTION 'Unexpected questions'; END IF;
 ELSE
  IF has_any_column_privilege('mobile.tournament_questions','SELECT')
      OR logic_cup_state()->>'status' IS DISTINCT FROM 'UNAVAILABLE'
  THEN RAISE EXCEPTION 'Logic Cup draft or question bank leaked'; END IF;
 END IF;
 INSERT INTO progress_records(user_id,lesson_id,completed,fraction) VALUES(actor(),tenant(),false,0.4);
 UPDATE progress_records SET completed=true,fraction=1 WHERE user_id=actor();
 IF NOT EXISTS(SELECT FROM progress_records WHERE completed AND fraction=1 AND score=0)
 THEN RAISE EXCEPTION 'Progress unavailable'; END IF;
 BEGIN
  UPDATE progress_records SET score=99;
  RAISE EXCEPTION 'Self-grading accepted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 BEGIN
  UPDATE organization_members SET role='ORG_ADMIN';
  RAISE EXCEPTION 'Role elevation accepted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 BEGIN
  INSERT INTO safety_reviews(subject_id,kind,evidence_ref,policy_version,expires_at)
  VALUES(actor(),'ADULT',gen_random_uuid(),'v1',now()+interval '1 day');
  RAISE EXCEPTION 'Consent elevation accepted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 BEGIN
  INSERT INTO courses(organization_id,title) VALUES(tenant(),'spoof');
  RAISE EXCEPTION 'Student authoring accepted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 BEGIN
  INSERT INTO user_learning_resume(user_id,course_id,last_lesson_id)
   VALUES(actor(),tenant(),'10000000-0000-4000-8000-000000000002');
  RAISE EXCEPTION 'Wrong resume lesson accepted';
 EXCEPTION WHEN foreign_key_violation THEN NULL; END;
 IF current_setting('app.release')='14' THEN
  BEGIN
   INSERT INTO user_game_records(user_id,game_type,difficulty,score,xp_earned)
    VALUES(actor(),'MATH_SPEED','EASY',1000,9999);
   RAISE EXCEPTION 'Direct game record insert accepted';
  EXCEPTION WHEN insufficient_privilege THEN NULL; END;
  BEGIN
   UPDATE profiles SET level_xp=99999 WHERE id=actor();
   RAISE EXCEPTION 'Direct XP elevation accepted';
  EXCEPTION WHEN insufficient_privilege THEN NULL; END;
  IF has_table_privilege('mobile.user_game_records','SELECT') OR EXISTS(
     SELECT FROM pg_proc WHERE pronamespace='mobile'::regnamespace AND proname='record_verified_game_session'
  ) THEN RAISE EXCEPTION 'Unexpected game storage access'; END IF;
 ELSE
 -- V15: Game records require server-verified function; direct write or XP elevation is blocked.
 BEGIN
  INSERT INTO user_game_records(user_id,session_id,game_type,difficulty,score,xp_earned)
   VALUES(actor(),'spoof_session_01','MATH_SPEED','EASY',1000,9999);
  RAISE EXCEPTION 'Direct game record insert accepted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 BEGIN
  UPDATE profiles SET level_xp=99999, coins=99999 WHERE id=actor();
  RAISE EXCEPTION 'Direct XP/coins elevation accepted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 IF NOT EXISTS(
   SELECT FROM record_verified_game_session('verify_game_s1','MATH_SPEED','MEDIUM','JUNIORS',5,5,0,25,5,now())
   WHERE newly_recorded AND xp_earned > 0 AND coins_earned > 0
 ) THEN RAISE EXCEPTION 'Verified game recording failed'; END IF;
 IF EXISTS(
   SELECT FROM record_verified_game_session('verify_game_s1','MATH_SPEED','MEDIUM','JUNIORS',5,5,0,25,5,now())
   WHERE newly_recorded
 ) THEN RAISE EXCEPTION 'Duplicate game session credited twice'; END IF;
 END IF;
END $$;
DO $$
BEGIN
 IF current_setting('app.release')::int >= 18 THEN
  IF to_regclass('mobile.curriculum_frameworks') IS NULL OR to_regclass('mobile.course_units') IS NULL THEN
   RAISE EXCEPTION 'V18 curriculum tables missing';
  END IF;
  IF EXISTS (
   SELECT FROM pg_class c
   WHERE c.relnamespace='mobile'::regnamespace AND c.relname IN ('curriculum_frameworks','course_units') AND NOT c.relrowsecurity
  ) THEN RAISE EXCEPTION 'V18 tables missing RLS'; END IF;
  IF (SELECT count(*) FROM curriculum_frameworks) < 1 THEN
   RAISE EXCEPTION 'V18 curriculum frameworks not visible to tenant member';
  END IF;
  BEGIN
   INSERT INTO curriculum_frameworks(code,education_system,stage,title_ar,title_en)
    VALUES('SPOOF-FW','TEST','ALL','تجربة','Test');
   RAISE EXCEPTION 'Student inserted curriculum framework';
  EXCEPTION WHEN insufficient_privilege THEN NULL; END;
  DECLARE
   v_updated integer;
  BEGIN
   UPDATE courses SET title='spoof' WHERE id=tenant();
   GET DIAGNOSTICS v_updated = ROW_COUNT;
   IF v_updated <> 0 THEN RAISE EXCEPTION 'Student updated course'; END IF;
  END;
  BEGIN
   INSERT INTO course_units(course_id,title_ar,unit_order) VALUES(tenant(),'وحدة',1);
   RAISE EXCEPTION 'Student inserted course unit';
  EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 END IF;
END $$;
RESET ROLE;
DO $$
BEGIN
 IF current_setting('app.release')::int >= 18 THEN
  INSERT INTO courses(id,organization_id,title,content_status,program_type,child_reviewed_at) VALUES
   ('20000000-0000-4000-8000-000000000001','10000000-0000-4000-8000-000000000001','Published V18','PUBLISHED','SELF_PACED',now()),
   ('20000000-0000-4000-8000-000000000002','10000000-0000-4000-8000-000000000001','Draft V18','DRAFT','SCHOOL',now());
 END IF;
END $$;
SET LOCAL ROLE rtiqa_runtime;
DO $$
BEGIN
 IF current_setting('app.release')::int >= 18 THEN
  INSERT INTO enrollments(organization_id,user_id,course_id,status)
   VALUES(tenant(),actor(),'20000000-0000-4000-8000-000000000001','enrolled');
  RESET ROLE;
  UPDATE enrollments SET status='suspended' WHERE user_id=actor() AND course_id='20000000-0000-4000-8000-000000000001';
  SET LOCAL ROLE rtiqa_runtime;
  DECLARE
   v_unsuspend integer;
  BEGIN
   UPDATE enrollments SET status='enrolled' WHERE user_id=actor() AND course_id='20000000-0000-4000-8000-000000000001';
   GET DIAGNOSTICS v_unsuspend = ROW_COUNT;
   IF v_unsuspend <> 0 THEN RAISE EXCEPTION 'Suspended student self-reinstated'; END IF;
  END;
  RESET ROLE;
  UPDATE enrollments SET status='dropped' WHERE user_id=actor() AND course_id='20000000-0000-4000-8000-000000000001';
  SET LOCAL ROLE rtiqa_runtime;
  UPDATE enrollments SET status='enrolled' WHERE user_id=actor() AND course_id='20000000-0000-4000-8000-000000000001';
  IF NOT EXISTS (SELECT FROM enrollments WHERE user_id=actor() AND course_id='20000000-0000-4000-8000-000000000001' AND status='enrolled')
  THEN RAISE EXCEPTION 'Dropped student could not rejoin published course'; END IF;
  BEGIN
   INSERT INTO enrollments(organization_id,user_id,course_id,status)
    VALUES(tenant(),actor(),'20000000-0000-4000-8000-000000000002','enrolled');
   RAISE EXCEPTION 'Student enrolled in DRAFT course';
  EXCEPTION WHEN insufficient_privilege THEN NULL; END;
  BEGIN
   INSERT INTO enrollments(organization_id,user_id,course_id,status)
    VALUES('10000000-0000-4000-8000-000000000002',actor(),'10000000-0000-4000-8000-000000000002','enrolled');
   RAISE EXCEPTION 'Student enrolled in foreign-tenant course';
  EXCEPTION WHEN insufficient_privilege THEN NULL; END;
  IF NOT EXISTS (SELECT FROM localized_courses WHERE id='20000000-0000-4000-8000-000000000001' AND program_type='SELF_PACED')
  THEN RAISE EXCEPTION 'localized_courses missing V18 program_type'; END IF;
  SET LOCAL app.current_user_id='00000000-0000-4000-8000-000000000003';
  INSERT INTO course_units(id,course_id,title_ar,unit_order)
   VALUES('30000000-0000-4000-8000-000000000001','20000000-0000-4000-8000-000000000002','الوحدة الأولى',1);
  INSERT INTO lessons(id,course_id,unit_id,title,content,module_order,estimated_minutes)
   VALUES('40000000-0000-4000-8000-000000000001','20000000-0000-4000-8000-000000000002','30000000-0000-4000-8000-000000000001','درس مطابق','محتوى',1,10);
  BEGIN
   INSERT INTO lessons(id,course_id,unit_id,title,content,module_order,estimated_minutes)
    VALUES('40000000-0000-4000-8000-000000000002','20000000-0000-4000-8000-000000000001','30000000-0000-4000-8000-000000000001','درس غير مطابق','محتوى',1,10);
   RAISE EXCEPTION 'Lesson linked to unit of a different course';
  EXCEPTION WHEN foreign_key_violation THEN NULL; END;
  UPDATE courses SET content_status='IN_REVIEW', updated_at=now() WHERE id='20000000-0000-4000-8000-000000000002';
  IF NOT EXISTS (SELECT FROM courses WHERE id='20000000-0000-4000-8000-000000000002' AND content_status='IN_REVIEW')
  THEN RAISE EXCEPTION 'Teacher failed to read/update non-published course'; END IF;
  BEGIN
   INSERT INTO curriculum_frameworks(code,education_system,stage,title_ar,title_en)
    VALUES('TEACHER-FW','TEST','ALL','تجربة','Test');
   RAISE EXCEPTION 'Teacher mutated curriculum framework';
  EXCEPTION WHEN insufficient_privilege THEN NULL; END;
  RESET ROLE;
  DELETE FROM course_units WHERE id='30000000-0000-4000-8000-000000000001';
  IF NOT EXISTS (SELECT FROM lessons WHERE id='40000000-0000-4000-8000-000000000001' AND course_id='20000000-0000-4000-8000-000000000002' AND unit_id IS NULL)
  THEN RAISE EXCEPTION 'Deleting course unit did not preserve lesson with null unit_id'; END IF;
  SET LOCAL ROLE rtiqa_runtime;
  SET LOCAL app.current_user_id='00000000-0000-4000-8000-000000000001';
 END IF;
END $$;
DO $$ BEGIN
 IF NOT allow_learning() OR NOT allow_learning() THEN RAISE EXCEPTION 'Valid usage denied'; END IF;
 INSERT INTO privacy_requests(subject_id,action) VALUES(actor(),'EXPORT');
 BEGIN
  INSERT INTO privacy_requests(subject_id,action) VALUES('00000000-0000-4000-8000-000000000003','ERASURE');
  RAISE EXCEPTION 'Cross-account request'; EXCEPTION WHEN insufficient_privilege THEN NULL;
 END;
END $$;
RESET ROLE;
UPDATE learning_usage SET active_minutes=60,last_minute=now()-interval '1 minute';
SET LOCAL ROLE rtiqa_runtime;
DO $$ BEGIN
 IF date_trunc('day',now(),'UTC')=date_trunc('day',now()-interval '1 minute','UTC') AND allow_learning()
 THEN RAISE EXCEPTION 'Daily quota exceeded'; END IF;
 INSERT INTO privacy_requests(subject_id,action) VALUES(actor(),'REVOKE_CONSENT');
 IF clearance() IS NOT NULL THEN RAISE EXCEPTION 'Withdrawal not applied'; END IF;
END $$;
RESET ROLE;
UPDATE safety_reviews SET revoked_at=now() WHERE subject_id='00000000-0000-4000-8000-000000000002';
DELETE FROM auth.sessions;
SET LOCAL ROLE rtiqa_runtime;
DO $$ BEGIN
 IF clearance() IS NOT NULL OR EXISTS(SELECT FROM courses) OR live_session(actor())
 THEN RAISE EXCEPTION 'Revoked guardian or session remained valid'; END IF;
END $$;
SET LOCAL app.current_tenant_id='10000000-0000-4000-8000-000000000002';
DO $$ BEGIN
 IF member_role() IS NOT NULL OR EXISTS (SELECT FROM localized_courses)
 THEN RAISE EXCEPTION 'Tenant crossover'; END IF;
END $$;
SET LOCAL app.current_user_id='00000000-0000-4000-8000-000000000003';
SET LOCAL app.current_tenant_id='10000000-0000-4000-8000-000000000001';
DO $$ BEGIN
 IF (SELECT count(*) FROM academic_classes)<>1 OR (SELECT count(*) FROM class_students)<>1
 OR (SELECT count(*) FROM profiles)<>1 OR (SELECT count(*) FROM roster_names)<>1 THEN RAISE EXCEPTION 'Teacher assignment isolation'; END IF;
END $$;
RESET ROLE;
UPDATE organizations SET status='SUSPENDED';
SET LOCAL ROLE rtiqa_runtime;
DO $$ BEGIN
 IF member_role() IS NOT NULL OR EXISTS(SELECT FROM courses) THEN RAISE EXCEPTION 'Suspended tenant'; END IF;
END $$;
ROLLBACK;
SET ROLE rtiqa_runtime;
DO $$ BEGIN
 IF mobile.actor() IS NOT NULL OR mobile.tenant() IS NOT NULL OR EXISTS(SELECT FROM mobile.profiles)
 THEN RAISE EXCEPTION 'Identity persisted'; END IF;
END $$;
RESET ROLE;
