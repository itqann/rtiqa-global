CREATE TABLE class_teachers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    class_id UUID NOT NULL REFERENCES academic_classes(id) ON DELETE CASCADE,
    teacher_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_class_teacher UNIQUE (class_id, teacher_id)
);

-- Performance & Foreign Key Lookup Indexes
-- 1. Find teachers for a class: WHERE class_id = ?

-- 2. Find classes for a teacher: WHERE teacher_id = ?
CREATE INDEX idx_class_teachers_teacher_id ON class_teachers(teacher_id);
