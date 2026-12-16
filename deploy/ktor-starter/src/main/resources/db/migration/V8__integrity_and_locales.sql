-- A course, class or track cannot point at a membership in another organization.
ALTER TABLE courses ADD UNIQUE (organization_id,id);
ALTER TABLE academic_classes ADD UNIQUE (organization_id,id);
ALTER TABLE learning_paths ADD UNIQUE (organization_id,id);
ALTER TABLE lessons ADD UNIQUE (course_id,id);
ALTER TABLE enrollments ADD organization_id uuid NOT NULL,
  ADD FOREIGN KEY (organization_id,course_id) REFERENCES courses(organization_id,id) ON DELETE CASCADE,
  ADD FOREIGN KEY (organization_id,user_id) REFERENCES organization_members(organization_id,user_id) ON DELETE CASCADE;
ALTER TABLE class_students ADD organization_id uuid NOT NULL,
  ADD FOREIGN KEY (organization_id,class_id) REFERENCES academic_classes(organization_id,id) ON DELETE CASCADE,
  ADD FOREIGN KEY (organization_id,student_id) REFERENCES organization_members(organization_id,user_id) ON DELETE CASCADE;
ALTER TABLE class_teachers ADD organization_id uuid NOT NULL,
  ADD FOREIGN KEY (organization_id,class_id) REFERENCES academic_classes(organization_id,id) ON DELETE CASCADE,
  ADD FOREIGN KEY (organization_id,teacher_id) REFERENCES organization_members(organization_id,user_id) ON DELETE CASCADE;
ALTER TABLE learning_path_courses ADD organization_id uuid NOT NULL,
  ADD FOREIGN KEY (organization_id,path_id) REFERENCES learning_paths(organization_id,id) ON DELETE CASCADE,
  ADD FOREIGN KEY (organization_id,course_id) REFERENCES courses(organization_id,id) ON DELETE CASCADE,
  ADD UNIQUE(path_id,course_id), ADD CHECK (step_order > 0);
ALTER TABLE user_learning_resume ADD CHECK (last_position_seconds >= 0),
  ADD FOREIGN KEY (course_id,last_lesson_id) REFERENCES lessons(course_id,id) ON DELETE CASCADE;
ALTER TABLE gradebook_assessments ADD UNIQUE(class_id,id);
ALTER TABLE gradebook_scores ADD class_id uuid NOT NULL,
  ADD FOREIGN KEY (class_id,assessment_id) REFERENCES gradebook_assessments(class_id,id) ON DELETE CASCADE,
  ADD FOREIGN KEY (class_id,student_id) REFERENCES class_students(class_id,student_id) ON DELETE CASCADE;

CREATE FUNCTION validate_grade() RETURNS trigger LANGUAGE plpgsql
SET search_path = pg_catalog,mobile,pg_temp AS $$
BEGIN
  IF NEW.score > (SELECT max_score FROM gradebook_assessments WHERE id=NEW.assessment_id FOR UPDATE)
  THEN RAISE EXCEPTION 'score exceeds maximum' USING ERRCODE='23514'; END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER grade_bound BEFORE INSERT OR UPDATE ON gradebook_scores
FOR EACH ROW EXECUTE FUNCTION validate_grade();
CREATE FUNCTION validate_maximum() RETURNS trigger LANGUAGE plpgsql
SET search_path = pg_catalog,mobile,pg_temp AS $$
BEGIN
  IF EXISTS (SELECT FROM gradebook_scores WHERE assessment_id=NEW.id AND score>NEW.max_score)
  THEN RAISE EXCEPTION 'maximum below recorded grade' USING ERRCODE='23514'; END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER assessment_bound BEFORE UPDATE OF max_score ON gradebook_assessments
FOR EACH ROW EXECUTE FUNCTION validate_maximum();

ALTER TABLE tournaments ADD CHECK (end_time>start_time);
ALTER TABLE tournament_stages ADD CHECK (end_time>start_time);
ALTER TABLE tournament_questions ADD UNIQUE(tournament_id,id);
ALTER TABLE tournament_participants ADD UNIQUE(tournament_id,id);
ALTER TABLE tournament_answers ADD tournament_id uuid NOT NULL,
  ADD FOREIGN KEY(tournament_id,question_id) REFERENCES tournament_questions(tournament_id,id) ON DELETE CASCADE,
  ADD FOREIGN KEY(tournament_id,participant_id) REFERENCES tournament_participants(tournament_id,id) ON DELETE CASCADE;
ALTER TABLE tournament_appeals ADD FOREIGN KEY(tournament_id,question_id)
  REFERENCES tournament_questions(tournament_id,id) ON DELETE SET NULL (question_id);
CREATE UNIQUE INDEX participant_certificate ON tournament_participants(certificate_id) WHERE certificate_id IS NOT NULL;

-- Locale tags are canonicalized by java.util.Locale at the request boundary.
CREATE DOMAIN locale_tag AS text CHECK (VALUE ~ '^[a-z]{2,8}(-[A-Za-z0-9]{1,8})*$' AND length(VALUE)<=63);
ALTER TABLE profiles ADD preferred_locale locale_tag, ADD time_zone text NOT NULL DEFAULT 'UTC';
ALTER TABLE organizations ADD default_locale locale_tag NOT NULL DEFAULT 'ar';
CREATE TABLE course_translations (
 course_id uuid REFERENCES courses ON DELETE CASCADE, locale locale_tag,
 title text NOT NULL CHECK (btrim(title)<>''), description text,
 PRIMARY KEY(course_id,locale)
);
CREATE TABLE lesson_translations (
 lesson_id uuid REFERENCES lessons ON DELETE CASCADE, locale locale_tag,
 title text NOT NULL CHECK (btrim(title)<>''), content text,
 PRIMARY KEY(lesson_id,locale)
);
CREATE INDEX course_page ON courses(organization_id,created_at,id);
CREATE INDEX membership_login ON organization_members(user_id,created_at,organization_id) WHERE status='ACTIVE';
CREATE INDEX progress_by_lesson ON progress_records(lesson_id);
CREATE INDEX track_course ON learning_path_courses(course_id);
CREATE INDEX bookmark_course ON course_bookmarks(course_id);
CREATE INDEX resume_lesson ON user_learning_resume(last_lesson_id);
CREATE INDEX export_by_user ON user_data_exports(user_id,created_at);
CREATE INDEX answer_by_question ON tournament_answers(question_id);
CREATE INDEX appeal_by_user ON tournament_appeals(user_id);
CREATE INDEX notifications_user ON tournament_notifications(user_id,created_at);
CREATE INDEX team_by_captain ON tournament_teams(captain_user_id);
CREATE INDEX team_by_member ON tournament_team_members(user_id);
CREATE INDEX stage_by_user ON tournament_stage_participants(user_id);
