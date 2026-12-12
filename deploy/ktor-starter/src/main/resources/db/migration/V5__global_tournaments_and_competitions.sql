-- RTIQA Global: Tournaments, Competitions, Anti-Cheat Scoring & Leaderboards
-- Supports asynchronous & live competitions, child privacy pseudonym protection, and immutable audit

CREATE TABLE IF NOT EXISTS tournaments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug VARCHAR(100) UNIQUE NOT NULL,
    title_ar VARCHAR(255) NOT NULL,
    title_en VARCHAR(255) NOT NULL,
    description_ar TEXT NOT NULL,
    description_en TEXT NOT NULL,
    scope VARCHAR(50) NOT NULL DEFAULT 'GLOBAL' CHECK (scope IN ('LOCAL', 'NATIONAL', 'GLOBAL')),
    category VARCHAR(50) NOT NULL DEFAULT 'MATH' CHECK (category IN ('MATH', 'SCIENCE_LOGIC', 'AI_CODING', 'LANGUAGE')),
    age_group VARCHAR(50) NOT NULL DEFAULT 'ALL' CHECK (age_group IN ('PRIMARY', 'INTERMEDIATE', 'SECONDARY', 'OPEN', 'ALL')),
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('DRAFT', 'UPCOMING', 'ACTIVE', 'EVALUATION', 'COMPLETED')),
    start_time TIMESTAMPTZ NOT NULL DEFAULT NOW() - INTERVAL '1 day',
    end_time TIMESTAMPTZ NOT NULL DEFAULT NOW() + INTERVAL '7 days',
    duration_minutes INT NOT NULL DEFAULT 15 CHECK (duration_minutes >= 3 AND duration_minutes <= 180),
    total_questions INT NOT NULL DEFAULT 5 CHECK (total_questions >= 1 AND total_questions <= 100),
    reward_xp INT NOT NULL DEFAULT 500 CHECK (reward_xp >= 0),
    reward_coins INT NOT NULL DEFAULT 50 CHECK (reward_coins >= 0),
    badge_id VARCHAR(100) DEFAULT 'badge_tournament_champion',
    requires_parent_consent BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS tournament_questions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tournament_id UUID NOT NULL REFERENCES tournaments(id) ON DELETE CASCADE,
    question_index INT NOT NULL,
    prompt_ar TEXT NOT NULL,
    prompt_en TEXT NOT NULL,
    options_ar TEXT NOT NULL, -- JSON array string of choices
    options_en TEXT NOT NULL,
    correct_option_index INT NOT NULL CHECK (correct_option_index >= 0),
    explanation_ar TEXT,
    explanation_en TEXT,
    points INT NOT NULL DEFAULT 20,
    CONSTRAINT unique_tournament_question_idx UNIQUE (tournament_id, question_index)
);

CREATE TABLE IF NOT EXISTS tournament_participants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tournament_id UUID NOT NULL REFERENCES tournaments(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    registered_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    status VARCHAR(50) NOT NULL DEFAULT 'REGISTERED' CHECK (status IN ('REGISTERED', 'IN_PROGRESS', 'SUBMITTED', 'DISQUALIFIED')),
    start_time TIMESTAMPTZ,
    end_time TIMESTAMPTZ,
    score INT NOT NULL DEFAULT 0 CHECK (score >= 0),
    correct_answers INT NOT NULL DEFAULT 0 CHECK (correct_answers >= 0),
    time_taken_seconds INT NOT NULL DEFAULT 0 CHECK (time_taken_seconds >= 0),
    leaderboard_rank INT,
    is_reward_claimed BOOLEAN NOT NULL DEFAULT FALSE,
    certificate_id VARCHAR(100),
    CONSTRAINT unique_participant_tournament UNIQUE (tournament_id, user_id)
);

CREATE TABLE IF NOT EXISTS tournament_answers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    participant_id UUID NOT NULL REFERENCES tournament_participants(id) ON DELETE CASCADE,
    question_id UUID NOT NULL REFERENCES tournament_questions(id) ON DELETE CASCADE,
    selected_option_index INT NOT NULL,
    is_correct BOOLEAN NOT NULL DEFAULT FALSE,
    points_awarded INT NOT NULL DEFAULT 0,
    answered_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_participant_question UNIQUE (participant_id, question_id)
);

-- Indexes for high performance querying
CREATE INDEX IF NOT EXISTS idx_tournaments_status ON tournaments(status);
CREATE INDEX IF NOT EXISTS idx_tournaments_scope ON tournaments(scope);
CREATE INDEX IF NOT EXISTS idx_tournaments_category ON tournaments(category);
CREATE INDEX IF NOT EXISTS idx_tournament_part_user ON tournament_participants(user_id);
CREATE INDEX IF NOT EXISTS idx_tournament_part_score ON tournament_participants(tournament_id, score DESC, time_taken_seconds ASC);

-- Seed initial global tournaments
INSERT INTO tournaments (
    id, slug, title_ar, title_en, description_ar, description_en, scope, category, age_group, status, duration_minutes, total_questions, reward_xp, reward_coins, badge_id
) VALUES (
    '00000000-0000-0000-0001-000000000001',
    'global-math-olympiad-2026',
    'أولمبياد رتقاء العالمي للرياضيات الذهنية 2026',
    'Rtiqa Global Mental Math Olympiad 2026',
    'منافسة دولية كبرى في الحساب الذهني وسرعة البديهة والأنماط الرقمية للمتعلمين حول العالم.',
    'Premier international championship in mental math speed, numerical agility, and logic patterns.',
    'GLOBAL',
    'MATH',
    'ALL',
    'ACTIVE',
    15,
    5,
    750,
    75,
    'badge_olympiad_math_2026'
) ON CONFLICT (id) DO NOTHING;

INSERT INTO tournament_questions (
    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, explanation_ar, explanation_en, points
) VALUES (
    '00000000-0000-0000-0002-000000000001',
    '00000000-0000-0000-0001-000000000001',
    1,
    'ما ناتج العملية: 147 + 258؟',
    'What is the result of: 147 + 258?',
    '["395", "405", "415", "407"]',
    '["395", "405", "415", "407"]',
    1,
    '147 + 258 = (147 + 250) + 8 = 397 + 8 = 405.',
    '147 + 258 = 405 by decomposing 258 into 250 + 8.',
    20
) ON CONFLICT (tournament_id, question_index) DO NOTHING;

INSERT INTO tournament_questions (
    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, explanation_ar, explanation_en, points
) VALUES (
    '00000000-0000-0000-0002-000000000002',
    '00000000-0000-0000-0001-000000000001',
    2,
    'ما هو العدد التالي في المتتالية: 3، 6، 12، 24، ...؟',
    'What is the next number in the sequence: 3, 6, 12, 24, ...?',
    '["36", "48", "30", "42"]',
    '["36", "48", "30", "42"]',
    1,
    'النمط هو مضاعفة العدد السابق (ضرب في 2): 24 × 2 = 48.',
    'Each term is multiplied by 2: 24 * 2 = 48.',
    20
) ON CONFLICT (tournament_id, question_index) DO NOTHING;

INSERT INTO tournament_questions (
    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, explanation_ar, explanation_en, points
) VALUES (
    '00000000-0000-0000-0002-000000000003',
    '00000000-0000-0000-0001-000000000001',
    3,
    'إذا كان سعر 4 كتب يساوي 80 ريالاً، فما سعر 7 كتب من نفس النوع؟',
    'If 4 books cost 80 coins, how much do 7 books of the same type cost?',
    '["120", "140", "150", "160"]',
    '["120", "140", "150", "160"]',
    1,
    'سعر الكتاب الواحد = 80 ÷ 4 = 20. إذن سعر 7 كتب = 7 × 20 = 140.',
    'Cost per book = 80 / 4 = 20. Total for 7 books = 7 * 20 = 140.',
    20
) ON CONFLICT (tournament_id, question_index) DO NOTHING;

INSERT INTO tournament_questions (
    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, explanation_ar, explanation_en, points
) VALUES (
    '00000000-0000-0000-0002-000000000004',
    '00000000-0000-0000-0001-000000000001',
    4,
    'ما ناتج: 25 × 16؟',
    'What is: 25 * 16?',
    '["350", "380", "400", "420"]',
    '["350", "380", "400", "420"]',
    2,
    '25 × 16 = 25 × 4 × 4 = 100 × 4 = 400.',
    '25 * 16 = 25 * 4 * 4 = 100 * 4 = 400.',
    20
) ON CONFLICT (tournament_id, question_index) DO NOTHING;

INSERT INTO tournament_questions (
    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, explanation_ar, explanation_en, points
) VALUES (
    '00000000-0000-0000-0002-000000000005',
    '00000000-0000-0000-0001-000000000001',
    5,
    'مربع مساحته 64 سم²، ما هو محيطه؟',
    'A square has an area of 64 cm². What is its perimeter?',
    '["24 سم", "32 سم", "16 سم", "48 سم"]',
    '["24 cm", "32 cm", "16 cm", "48 cm"]',
    1,
    'طول ضلع المربع = جذر 64 = 8 سم. المحيط = 8 × 4 = 32 سم.',
    'Side length = sqrt(64) = 8 cm. Perimeter = 8 * 4 = 32 cm.',
    20
) ON CONFLICT (tournament_id, question_index) DO NOTHING;

-- Seed Second Tournament: National AI & Logic Cup
INSERT INTO tournaments (
    id, slug, title_ar, title_en, description_ar, description_en, scope, category, age_group, status, duration_minutes, total_questions, reward_xp, reward_coins, badge_id
) VALUES (
    '00000000-0000-0000-0001-000000000002',
    'national-ai-logic-cup-2026',
    'كأس المنطق والذكاء الاصطناعي الوطني',
    'National AI & Logic Thinking Cup',
    'بطولة وطنية في التفكير الخوارزمي، حل المشكلات المعقدة، وأساسيات الذكاء الاصطناعي.',
    'Championship in algorithmic deduction, complex problem-solving, and AI fundamentals.',
    'NATIONAL',
    'AI_CODING',
    'ALL',
    'ACTIVE',
    20,
    3,
    600,
    60,
    'badge_ai_logic_cup_2026'
) ON CONFLICT (id) DO NOTHING;

INSERT INTO tournament_questions (
    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, explanation_ar, explanation_en, points
) VALUES (
    '00000000-0000-0000-0003-000000000001',
    '00000000-0000-0000-0001-000000000002',
    1,
    'أي من الخوارزميات التالية تُستخدم لإيجاد أقصر مسار في الرسوم البيانية الموزونة ذات الأوزان غير السالبة؟',
    'Which algorithm finds the shortest path in weighted graphs with non-negative weights?',
    '["خوارزمية دكسترا (Dijkstra)", "خوارزمية بابل سورت (Bubble Sort)", "خوارزمية البحث الخطي", "خوارزمية فوربس"]',
    '["Dijkstra Algorithm", "Bubble Sort", "Linear Search", "Forbes Algorithm"]',
    0,
    'خوارزمية دكسترا هي المعيار الأساسي لحساب أقصر مسار بين العقد في الرسوم البيانية الموزونة إيجابياً.',
    'Dijkstra is the standard algorithm for shortest path calculation with non-negative edge weights.',
    30
) ON CONFLICT (tournament_id, question_index) DO NOTHING;

INSERT INTO tournament_questions (
    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, explanation_ar, explanation_en, points
) VALUES (
    '00000000-0000-0000-0003-000000000002',
    '00000000-0000-0000-0001-000000000002',
    2,
    'في التعلم الآلي، ما هو المصطلح الذي يصف أداء النموذج الممتاز على بيانات التدريب والضعيف على البيانات الجديدة؟',
    'In Machine Learning, what term describes excellent training performance but poor generalization to unseen data?',
    '["الإفراط في الملاءمة (Overfitting)", "النقص في الملاءمة (Underfitting)", "الانحدار الخطي", "التطبيع (Normalization)"]',
    '["Overfitting", "Underfitting", "Linear Regression", "Normalization"]',
    0,
    'Overfitting يحدث عندما يحفظ النموذج الضوضاء في بيانات التدريب بدلاً من تعميم الأنماط.',
    'Overfitting occurs when a model learns noise in training data instead of generalizing patterns.',
    35
) ON CONFLICT (tournament_id, question_index) DO NOTHING;

INSERT INTO tournament_questions (
    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, explanation_ar, explanation_en, points
) VALUES (
    '00000000-0000-0000-0003-000000000003',
    '00000000-0000-0000-0001-000000000002',
    3,
    'ما هو التعقيد الزمني الزمني (Time Complexity) للبحث الثنائي (Binary Search) في مصفوفة مرتبة؟',
    'What is the time complexity of Binary Search in a sorted array?',
    '["O(1)", "O(log n)", "O(n)", "O(n²)"]',
    '["O(1)", "O(log n)", "O(n)", "O(n²)"]',
    1,
    'البحث الثنائي يقلص مجال البحث للنصف في كل خطوة، مما يعطي تعقيداً لوغاريتمياً O(log n).',
    'Binary search halves the search space each step, yielding logarithmic O(log n) time.',
    35
) ON CONFLICT (tournament_id, question_index) DO NOTHING;
