-- RTIQA Global: V18 Global Curriculum Hierarchy, Units, OER Licensing Metadata,
-- Educator Authoring Grants, Self-Enrollment & Strict Multi-Tenant RLS.
-- Additive migration sequenced AFTER V15 (games sync), V16 (math scoring), and V17 (unified games).
-- Preserves V1–V17 contracts, V8 composite tenant FKs, V10 view column orders,
-- V11 child-safety restrictions, and least-privilege rtiqa_runtime.

-- 1. Global Curriculum Frameworks Registry (honest availability tracking)
CREATE TABLE curriculum_frameworks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(100) UNIQUE NOT NULL,
    country_code CHAR(2) CHECK (country_code IS NULL OR country_code ~ '^[A-Z]{2}$'),
    education_system VARCHAR(100) NOT NULL,
    program_type VARCHAR(32) NOT NULL DEFAULT 'SCHOOL'
        CHECK (program_type IN ('SCHOOL', 'UNIVERSITY', 'VOCATIONAL', 'SELF_PACED')),
    stage VARCHAR(80) NOT NULL,
    grade_level VARCHAR(80),
    semester VARCHAR(50),
    language_code VARCHAR(16) NOT NULL DEFAULT 'ar',
    title_ar VARCHAR(255) NOT NULL CHECK (btrim(title_ar) <> ''),
    title_en VARCHAR(255) NOT NULL CHECK (btrim(title_en) <> ''),
    description_ar TEXT NOT NULL DEFAULT '',
    description_en TEXT NOT NULL DEFAULT '',
    availability_status VARCHAR(32) NOT NULL DEFAULT 'COMING_SOON'
        CHECK (availability_status IN ('AVAILABLE', 'IN_REVIEW', 'COMING_SOON')),
    license_type VARCHAR(80),
    source_attribution TEXT,
    source_url TEXT CHECK (source_url IS NULL OR source_url ~ '^https?://'),
    verification_status VARCHAR(32) NOT NULL DEFAULT 'UNVERIFIED'
        CHECK (verification_status IN ('VERIFIED', 'REVIEW_PENDING', 'UNVERIFIED')),
    sort_order INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. Extend courses with global hierarchy, licensing/OER metadata, and honest status
ALTER TABLE courses
    ADD COLUMN IF NOT EXISTS program_type VARCHAR(32) NOT NULL DEFAULT 'SELF_PACED'
        CHECK (program_type IN ('SCHOOL', 'UNIVERSITY', 'VOCATIONAL', 'SELF_PACED')),
    ADD COLUMN IF NOT EXISTS country_code CHAR(2)
        CHECK (country_code IS NULL OR country_code ~ '^[A-Z]{2}$'),
    ADD COLUMN IF NOT EXISTS education_system VARCHAR(100),
    ADD COLUMN IF NOT EXISTS stage VARCHAR(80),
    ADD COLUMN IF NOT EXISTS grade_level VARCHAR(80),
    ADD COLUMN IF NOT EXISTS semester VARCHAR(50),
    ADD COLUMN IF NOT EXISTS language_code VARCHAR(16) NOT NULL DEFAULT 'ar',
    ADD COLUMN IF NOT EXISTS license_type VARCHAR(80),
    ADD COLUMN IF NOT EXISTS source_attribution TEXT,
    ADD COLUMN IF NOT EXISTS source_url TEXT CHECK (source_url IS NULL OR source_url ~ '^https?://'),
    ADD COLUMN IF NOT EXISTS verification_status VARCHAR(32) NOT NULL DEFAULT 'UNVERIFIED'
        CHECK (verification_status IN ('VERIFIED', 'REVIEW_PENDING', 'UNVERIFIED')),
    ADD COLUMN IF NOT EXISTS curriculum_framework_id UUID REFERENCES curriculum_frameworks(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

ALTER TABLE courses
    DROP CONSTRAINT IF EXISTS valid_course_content_status,
    ADD CONSTRAINT valid_course_content_status
        CHECK (content_status IN ('PUBLISHED', 'DRAFT', 'IN_REVIEW', 'COMING_SOON', 'ARCHIVED'));

-- 3. Course Units / Modules grouping lessons into coherent topics
CREATE TABLE course_units (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    course_id UUID NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    title_ar VARCHAR(255) NOT NULL CHECK (btrim(title_ar) <> ''),
    title_en VARCHAR(255),
    description_ar TEXT NOT NULL DEFAULT '',
    description_en TEXT,
    unit_order INT NOT NULL CHECK (unit_order > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_course_unit_order UNIQUE (course_id, unit_order),
    CONSTRAINT unique_course_unit_id_course UNIQUE (id, course_id)
);

-- 4. Extend lessons with unit association, topic tag, and OER attribution
-- Composite FK guarantees a lesson can only belong to a unit of the exact same course (and tenant).
ALTER TABLE lessons
    ADD COLUMN IF NOT EXISTS unit_id UUID,
    ADD COLUMN IF NOT EXISTS topic_tag VARCHAR(100),
    ADD COLUMN IF NOT EXISTS license_type VARCHAR(80),
    ADD COLUMN IF NOT EXISTS source_attribution TEXT,
    ADD COLUMN IF NOT EXISTS source_url TEXT CHECK (source_url IS NULL OR source_url ~ '^https?://'),
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

ALTER TABLE lessons
    DROP CONSTRAINT IF EXISTS fk_lessons_unit_same_course,
    ADD CONSTRAINT fk_lessons_unit_same_course
        FOREIGN KEY (unit_id, course_id)
        REFERENCES course_units (id, course_id)
        ON DELETE SET NULL (unit_id);

ALTER TABLE lessons
    DROP CONSTRAINT IF EXISTS valid_lesson_type,
    ADD CONSTRAINT valid_lesson_type
        CHECK (lesson_type IN ('INTERACTIVE', 'VIDEO', 'AUDIO', 'READING', 'SIMULATION', 'EXERCISE'));

-- 5. Indexes for global catalog discovery
CREATE INDEX IF NOT EXISTS idx_courses_program_type ON courses(program_type);
CREATE INDEX IF NOT EXISTS idx_courses_country_system ON courses(country_code, education_system);
CREATE INDEX IF NOT EXISTS idx_courses_stage_grade ON courses(stage, grade_level, semester);
CREATE INDEX IF NOT EXISTS idx_courses_framework_id ON courses(curriculum_framework_id);
CREATE INDEX IF NOT EXISTS idx_courses_status ON courses(content_status);
CREATE INDEX IF NOT EXISTS idx_course_units_course_order ON course_units(course_id, unit_order);
CREATE INDEX IF NOT EXISTS idx_lessons_unit_id ON lessons(unit_id);
CREATE INDEX IF NOT EXISTS idx_curriculum_frameworks_lookup
    ON curriculum_frameworks(program_type, country_code, availability_status, sort_order);

-- 6. Replace localized views preserving V10 column order and appending V7/V18 fields
CREATE OR REPLACE VIEW localized_courses WITH (security_invoker = true) AS
SELECT
    c.id,
    c.organization_id,
    COALESCE(t.title, c.title) AS title,
    COALESCE(t.description, c.description) AS description,
    c.category,
    c.level,
    c.duration_minutes,
    c.icon_url,
    c.created_at,
    c.discipline,
    c.target_age_group,
    c.content_status,
    c.is_offline_downloadable,
    c.title_en,
    c.description_en,
    c.program_type,
    c.country_code,
    c.education_system,
    c.stage,
    c.grade_level,
    c.semester,
    c.language_code,
    c.license_type,
    c.source_attribution,
    c.source_url,
    c.verification_status,
    c.curriculum_framework_id,
    c.updated_at
FROM courses c
JOIN organizations o ON o.id = c.organization_id
LEFT JOIN LATERAL (
    SELECT x.title, x.description
    FROM unnest(ARRAY[
        NULLIF(current_setting('app.locale', true), ''),
        split_part(current_setting('app.locale', true), '-', 1),
        o.default_locale::text
    ]) WITH ORDINALITY AS requested(tag, priority)
    JOIN course_translations x ON x.course_id = c.id AND x.locale = requested.tag
    ORDER BY requested.priority
    LIMIT 1
) t ON true;

CREATE OR REPLACE VIEW localized_lessons WITH (security_invoker = true) AS
SELECT
    l.id,
    l.course_id,
    COALESCE(t.title, l.title) AS title,
    COALESCE(t.content, l.content) AS content,
    l.module_order,
    l.audio_url,
    l.estimated_minutes,
    l.created_at,
    l.title_en,
    l.content_en,
    l.lesson_type,
    l.video_url,
    l.interactive_payload_json,
    l.skills_gained,
    l.unit_id,
    l.topic_tag,
    l.license_type,
    l.source_attribution,
    l.source_url,
    l.updated_at
FROM lessons l
JOIN courses c ON c.id = l.course_id
JOIN organizations o ON o.id = c.organization_id
LEFT JOIN LATERAL (
    SELECT x.title, x.content
    FROM unnest(ARRAY[
        NULLIF(current_setting('app.locale', true), ''),
        split_part(current_setting('app.locale', true), '-', 1),
        o.default_locale::text
    ]) WITH ORDINALITY AS requested(tag, priority)
    JOIN lesson_translations x ON x.lesson_id = l.id AND x.locale = requested.tag
    ORDER BY requested.priority
    LIMIT 1
) t ON true;

-- 7. Strict RLS and least-privilege runtime grants
-- Note: V9 already provides FOR ALL policies on course_bookmarks and user_learning_resume
-- scoped to user_id = actor() AND course_id IN (SELECT id FROM courses).
ALTER TABLE curriculum_frameworks ENABLE ROW LEVEL SECURITY;
ALTER TABLE course_units ENABLE ROW LEVEL SECURITY;

GRANT SELECT ON curriculum_frameworks, course_units TO rtiqa_runtime;
GRANT SELECT ON localized_courses, localized_lessons TO rtiqa_runtime;

-- Authenticated tenant members may read the global curriculum registry
CREATE POLICY frameworks_read ON curriculum_frameworks FOR SELECT TO rtiqa_runtime
    USING ((SELECT member_role()) IS NOT NULL);

-- Only organization/platform leadership (ORG_ADMIN, PRINCIPAL) may register or update global curriculum frameworks
GRANT INSERT(
    id, code, country_code, education_system, program_type, stage, grade_level, semester,
    language_code, title_ar, title_en, description_ar, description_en,
    availability_status, license_type, source_attribution, source_url, verification_status, sort_order,
    created_at, updated_at
), UPDATE(
    country_code, education_system, program_type, stage, grade_level, semester,
    language_code, title_ar, title_en, description_ar, description_en,
    availability_status, license_type, source_attribution, source_url, verification_status, sort_order, updated_at
) ON curriculum_frameworks TO rtiqa_runtime;

CREATE POLICY frameworks_insert ON curriculum_frameworks FOR INSERT TO rtiqa_runtime
    WITH CHECK ((SELECT member_role()) IN ('ORG_ADMIN', 'PRINCIPAL'));

CREATE POLICY frameworks_update ON curriculum_frameworks FOR UPDATE TO rtiqa_runtime
    USING ((SELECT member_role()) IN ('ORG_ADMIN', 'PRINCIPAL'))
    WITH CHECK ((SELECT member_role()) IN ('ORG_ADMIN', 'PRINCIPAL'));

-- Authorized educators in tenant may view non-published courses (DRAFT / IN_REVIEW / COMING_SOON)
CREATE POLICY courses_author_read ON courses FOR SELECT TO rtiqa_runtime
    USING (
        organization_id = (SELECT tenant())
        AND (SELECT member_role()) IN ('TEACHER', 'ORG_ADMIN', 'PRINCIPAL', 'VICE_PRINCIPAL')
    );

-- V11 revoked table-level INSERT on courses/lessons; grant explicit authoring columns
GRANT INSERT(
    title_en, description_en, target_age_group, discipline, content_status, is_offline_downloadable,
    program_type, country_code, education_system, stage, grade_level, semester, language_code,
    license_type, source_attribution, source_url, verification_status, curriculum_framework_id, updated_at
), UPDATE(
    title, description, category, level, duration_minutes, icon_url,
    title_en, description_en, target_age_group, discipline, content_status, is_offline_downloadable,
    program_type, country_code, education_system, stage, grade_level, semester, language_code,
    license_type, source_attribution, source_url, verification_status, curriculum_framework_id, updated_at
) ON courses TO rtiqa_runtime;

CREATE POLICY courses_update ON courses FOR UPDATE TO rtiqa_runtime
    USING (
        organization_id = (SELECT tenant())
        AND (SELECT member_role()) IN ('TEACHER', 'ORG_ADMIN', 'PRINCIPAL', 'VICE_PRINCIPAL')
    )
    WITH CHECK (
        organization_id = (SELECT tenant())
        AND (SELECT member_role()) IN ('TEACHER', 'ORG_ADMIN', 'PRINCIPAL', 'VICE_PRINCIPAL')
    );

-- Course units follow course visibility and educator authoring permissions
CREATE POLICY course_units_read ON course_units FOR SELECT TO rtiqa_runtime
    USING (course_id IN (SELECT id FROM courses));

GRANT INSERT(id, course_id, title_ar, title_en, description_ar, description_en, unit_order, created_at, updated_at),
      UPDATE(title_ar, title_en, description_ar, description_en, unit_order, updated_at)
    ON course_units TO rtiqa_runtime;

CREATE POLICY course_units_insert ON course_units FOR INSERT TO rtiqa_runtime
    WITH CHECK (
        course_id IN (SELECT id FROM courses)
        AND (SELECT member_role()) IN ('TEACHER', 'ORG_ADMIN', 'PRINCIPAL', 'VICE_PRINCIPAL')
    );

CREATE POLICY course_units_update ON course_units FOR UPDATE TO rtiqa_runtime
    USING (
        course_id IN (SELECT id FROM courses)
        AND (SELECT member_role()) IN ('TEACHER', 'ORG_ADMIN', 'PRINCIPAL', 'VICE_PRINCIPAL')
    )
    WITH CHECK (
        course_id IN (SELECT id FROM courses)
        AND (SELECT member_role()) IN ('TEACHER', 'ORG_ADMIN', 'PRINCIPAL', 'VICE_PRINCIPAL')
    );

-- Authorized educators may insert/update extended lesson fields belonging to their tenant's courses
GRANT INSERT(
    title_en, content_en, lesson_type, video_url, interactive_payload_json, skills_gained,
    unit_id, topic_tag, license_type, source_attribution, source_url, updated_at
), UPDATE(
    title, content, module_order, audio_url, estimated_minutes,
    title_en, content_en, lesson_type, video_url, interactive_payload_json, skills_gained,
    unit_id, topic_tag, license_type, source_attribution, source_url, updated_at
) ON lessons TO rtiqa_runtime;

CREATE POLICY lessons_update ON lessons FOR UPDATE TO rtiqa_runtime
    USING (
        course_id IN (SELECT id FROM courses)
        AND (SELECT member_role()) IN ('TEACHER', 'ORG_ADMIN', 'PRINCIPAL', 'VICE_PRINCIPAL')
    )
    WITH CHECK (
        course_id IN (SELECT id FROM courses)
        AND (SELECT member_role()) IN ('TEACHER', 'ORG_ADMIN', 'PRINCIPAL', 'VICE_PRINCIPAL')
    );

-- Learners may self-enroll only in PUBLISHED courses belonging to their active tenant.
-- Includes organization_id required by V8 composite foreign keys.
GRANT INSERT(id, organization_id, user_id, course_id, status, progress_percent, completed_lessons, enrolled_at)
    ON enrollments TO rtiqa_runtime;

CREATE POLICY enroll_self_insert ON enrollments FOR INSERT TO rtiqa_runtime
    WITH CHECK (
        organization_id = (SELECT tenant())
        AND user_id = (SELECT actor())
        AND status = 'enrolled'
        AND course_id IN (
            SELECT id FROM courses
            WHERE organization_id = (SELECT tenant()) AND content_status = 'PUBLISHED'
        )
    );

-- Allow learners to view their own dropped enrollments in the active tenant so PostgreSQL
-- SELECT+UPDATE rejoin works, without allowing self-reinstatement of suspended enrollments.
CREATE POLICY enroll_self_read_inactive ON enrollments FOR SELECT TO rtiqa_runtime
    USING (
        organization_id = (SELECT tenant())
        AND user_id = (SELECT actor())
        AND status = 'dropped'
        AND course_id IN (
            SELECT id FROM courses
            WHERE organization_id = (SELECT tenant()) AND content_status = 'PUBLISHED'
        )
    );

-- Allow dropped learners to rejoin a published course without allowing self-completion or unsuspend.
CREATE POLICY enroll_self_rejoin ON enrollments FOR UPDATE TO rtiqa_runtime
    USING (
        organization_id = (SELECT tenant())
        AND user_id = (SELECT actor())
        AND status = 'dropped'
        AND course_id IN (
            SELECT id FROM courses
            WHERE organization_id = (SELECT tenant()) AND content_status = 'PUBLISHED'
        )
    )
    WITH CHECK (
        organization_id = (SELECT tenant())
        AND user_id = (SELECT actor())
        AND status = 'enrolled'
        AND course_id IN (
            SELECT id FROM courses
            WHERE organization_id = (SELECT tenant()) AND content_status = 'PUBLISHED'
        )
    );

-- Keep progress writes strictly limited to active or completed enrollments.
CREATE POLICY progress_active_enrollment ON progress_records AS RESTRICTIVE TO rtiqa_runtime
    USING (
        user_id = (SELECT actor())
        AND lesson_id IN (
            SELECT l.id FROM lessons l
            JOIN enrollments e ON e.course_id = l.course_id
            WHERE e.user_id = (SELECT actor()) AND e.status IN ('enrolled', 'completed')
        )
    );

-- 8. Seed honest global curriculum framework directory (marked COMING_SOON until verified content is imported)
INSERT INTO curriculum_frameworks (
    code, country_code, education_system, program_type, stage, grade_level, semester,
    language_code, title_ar, title_en, description_ar, description_en,
    availability_status, verification_status, sort_order
) VALUES
    ('GLOBAL-OER-SELF-PACED', NULL, 'GLOBAL_OER', 'SELF_PACED', 'ALL', NULL, NULL,
     'ar', 'التعلم الذاتي المفتوح العالمي', 'Global Open Self-Paced Learning',
     'مقررات ذاتية مفتوحة المصدر قيد المراجعة والتوثيق.',
     'Open educational self-paced courses under verification and curation.',
     'COMING_SOON', 'REVIEW_PENDING', 1),
    ('SA-MOE-PRIMARY', 'SA', 'NATIONAL_K12', 'SCHOOL', 'PRIMARY', NULL, NULL,
     'ar', 'المنهج الوطني - المرحلة الابتدائية (السعودية)', 'National Curriculum - Primary (Saudi Arabia)',
     'هيكل المنهج مسجل وقيد انتظار استيراد المحتوى المرخص والمعتمد.',
     'Curriculum slot registered; awaiting licensed and verified content import.',
     'COMING_SOON', 'UNVERIFIED', 2),
    ('SA-MOE-SECONDARY', 'SA', 'NATIONAL_K12', 'SCHOOL', 'SECONDARY', NULL, NULL,
     'ar', 'المنهج الوطني - المرحلة الثانوية (السعودية)', 'National Curriculum - Secondary (Saudi Arabia)',
     'هيكل المنهج مسجل وقيد انتظار استيراد المحتوى المرخص والمعتمد.',
     'Curriculum slot registered; awaiting licensed and verified content import.',
     'COMING_SOON', 'UNVERIFIED', 3),
    ('INTL-IB-DP', NULL, 'IB', 'SCHOOL', 'DIPLOMA', NULL, NULL,
     'en', 'برنامج البكالوريا الدولية (IB)', 'International Baccalaureate (IB)',
     'إطار تعليمي دولي مسجل للتوسع القادم بمحتوى مرخص.',
     'International framework slot registered for future licensed expansion.',
     'COMING_SOON', 'UNVERIFIED', 4),
    ('GLOBAL-UNI-FOUNDATIONS', NULL, 'UNIVERSITY', 'UNIVERSITY', 'UNDERGRADUATE', NULL, NULL,
     'en', 'الأساسيات الجامعية المفتوحة', 'Open University Foundations',
     'مسارات جامعية تأسيسية قيد الإعداد وفق رخص مفتوحة.',
     'Foundational university tracks being curated under open licenses.',
     'COMING_SOON', 'REVIEW_PENDING', 5),
    ('GLOBAL-VOCATIONAL-TECH', NULL, 'VOCATIONAL', 'VOCATIONAL', 'PROFESSIONAL', NULL, NULL,
     'ar', 'التأهيل المهني والتقني التطبيقي', 'Applied Vocational & Technical Training',
     'برامج مهنية عملية قيد الإعداد مع شركاء التدريب المعتمدين.',
     'Practical vocational tracks under preparation with verified partners.',
     'COMING_SOON', 'UNVERIFIED', 6)
ON CONFLICT (code) DO NOTHING;
