-- Disposable CI database only. No data survives the transaction.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL search_path=mobile,pg_catalog,pg_temp;
DO $$
BEGIN
 IF current_database() <> 'foundation' OR EXISTS (SELECT FROM tournaments)
    OR EXISTS (SELECT FROM profiles) OR (SELECT count(*) FROM schema_history)<>10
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
INSERT INTO lessons(id,course_id,title,module_order) SELECT id,id,title,1 FROM courses;
INSERT INTO course_translations(course_id,locale,title) SELECT id,'fr','Cours' FROM courses;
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
DO $$
BEGIN
 IF (SELECT count(*) FROM profiles)<>1 OR (SELECT count(*) FROM courses)<>1
 OR EXISTS(SELECT FROM roster_names) OR EXISTS(SELECT FROM class_students) OR (SELECT title FROM localized_courses) IS DISTINCT FROM 'Cours'
 OR (SELECT count(*) FROM localized_lessons)<>1 OR member_role() IS DISTINCT FROM 'STUDENT'
 THEN RAISE EXCEPTION 'Student visibility or localization incorrect'; END IF;
 BEGIN
  UPDATE organization_members SET role='ORG_ADMIN';
  RAISE EXCEPTION 'Role elevation accepted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 BEGIN
  INSERT INTO user_child_safety(user_id,parent_consent_verified) VALUES(actor(),true);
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
