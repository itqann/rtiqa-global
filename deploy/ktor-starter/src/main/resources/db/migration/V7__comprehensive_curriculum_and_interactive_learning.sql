-- RTIQA Global: Comprehensive Curriculum, Structured Learning Paths, Multimedia Lessons & Skill Mastery

-- 1. Extend courses table with bilingual fields, age group and discipline
ALTER TABLE courses ADD COLUMN title_en VARCHAR(255);
ALTER TABLE courses ADD COLUMN description_en TEXT;
ALTER TABLE courses ADD COLUMN target_age_group VARCHAR(50) DEFAULT 'ALL';
ALTER TABLE courses ADD COLUMN discipline VARCHAR(100) DEFAULT 'MATH';
ALTER TABLE courses ADD COLUMN content_status VARCHAR(50) DEFAULT 'PUBLISHED';
ALTER TABLE courses ADD COLUMN is_offline_downloadable BOOLEAN DEFAULT TRUE;

-- 2. Extend lessons table with multimedia & interactive fields
ALTER TABLE lessons ADD COLUMN title_en VARCHAR(255);
ALTER TABLE lessons ADD COLUMN content_en TEXT;
ALTER TABLE lessons ADD COLUMN lesson_type VARCHAR(50) DEFAULT 'INTERACTIVE';
ALTER TABLE lessons ADD COLUMN video_url TEXT;
ALTER TABLE lessons ADD COLUMN interactive_payload_json TEXT;
ALTER TABLE lessons ADD COLUMN skills_gained VARCHAR(255);

-- 3. Learning Paths (المسارات التعليمية المتدرجة)
CREATE TABLE learning_paths (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    title_ar VARCHAR(255) NOT NULL,
    title_en VARCHAR(255) NOT NULL,
    description_ar TEXT NOT NULL,
    description_en TEXT NOT NULL,
    target_discipline VARCHAR(100) NOT NULL DEFAULT 'MATH',
    target_level VARCHAR(50) NOT NULL DEFAULT 'BEGINNER',
    target_age_group VARCHAR(50) NOT NULL DEFAULT 'ALL',
    total_courses INT NOT NULL DEFAULT 0,
    estimated_total_hours INT NOT NULL DEFAULT 10,
    icon_name VARCHAR(100) DEFAULT 'school',
    status VARCHAR(50) NOT NULL DEFAULT 'PUBLISHED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 4. Learning Path Courses association (Ordered milestones in a track)
CREATE TABLE learning_path_courses (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    path_id UUID NOT NULL REFERENCES learning_paths(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    step_order INT NOT NULL,
    is_milestone BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT unique_path_step UNIQUE (path_id, step_order)
);

-- 5. Course Bookmarks & Favorites (المكتبة التعليمية والمفضلة)
CREATE TABLE course_bookmarks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    bookmarked_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_user_course_bookmark UNIQUE (user_id, course_id)
);

-- 6. Learning Resume State (استئناف التعلم من آخر نقطة)
CREATE TABLE user_learning_resume (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    last_lesson_id UUID NOT NULL REFERENCES lessons(id) ON DELETE CASCADE,
    last_position_seconds INT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_user_course_resume UNIQUE (user_id, course_id)
);

-- 7. Skills Mastery Tracking (تتبع المهارات المكتسبة)
CREATE TABLE skills_mastery (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    skill_code VARCHAR(100) NOT NULL,
    skill_name_ar VARCHAR(255) NOT NULL,
    skill_name_en VARCHAR(255) NOT NULL,
    discipline VARCHAR(100) NOT NULL DEFAULT 'MATH',
    mastery_score INT NOT NULL DEFAULT 0 CHECK (mastery_score >= 0 AND mastery_score <= 100),
    last_assessed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_user_skill_code UNIQUE (user_id, skill_code)
);

-- Indexes for high speed catalog discovery and personalized recommendations
CREATE INDEX idx_courses_category ON courses(category);
CREATE INDEX idx_courses_level ON courses(level);
CREATE INDEX idx_courses_discipline ON courses(discipline);
CREATE INDEX idx_paths_discipline ON learning_paths(target_discipline);
