-- RTIQA Global: Tournaments, Competitions, Anti-Cheat Scoring & Leaderboards
-- Supports asynchronous & live competitions, child privacy pseudonym protection, and immutable audit

CREATE TABLE tournaments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug VARCHAR(100) UNIQUE NOT NULL,
    title_ar VARCHAR(255) NOT NULL,
    title_en VARCHAR(255) NOT NULL,
    description_ar TEXT NOT NULL,
    description_en TEXT NOT NULL,
    scope VARCHAR(50) NOT NULL DEFAULT 'GLOBAL' CHECK (scope IN ('LOCAL', 'NATIONAL', 'GLOBAL')),
    category VARCHAR(50) NOT NULL DEFAULT 'MATH' CHECK (category IN ('MATH', 'SCIENCE_LOGIC', 'AI_CODING', 'LANGUAGE')),
    age_group VARCHAR(50) NOT NULL DEFAULT 'ALL' CHECK (age_group IN ('PRIMARY', 'INTERMEDIATE', 'SECONDARY', 'OPEN', 'ALL')),
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'UPCOMING', 'ACTIVE', 'EVALUATION', 'COMPLETED')),
    start_time TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    end_time TIMESTAMPTZ NOT NULL DEFAULT NOW() + INTERVAL '7 days',
    duration_minutes INT NOT NULL DEFAULT 15 CHECK (duration_minutes >= 3 AND duration_minutes <= 180),
    total_questions INT NOT NULL DEFAULT 5 CHECK (total_questions >= 1 AND total_questions <= 100),
    reward_xp INT NOT NULL DEFAULT 500 CHECK (reward_xp >= 0),
    reward_coins INT NOT NULL DEFAULT 50 CHECK (reward_coins >= 0),
    badge_id VARCHAR(100) DEFAULT 'badge_tournament_champion',
    requires_parent_consent BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE tournament_questions (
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

CREATE TABLE tournament_participants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tournament_id UUID NOT NULL REFERENCES tournaments(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    registered_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    status VARCHAR(50) NOT NULL DEFAULT 'REGISTERED' CHECK (status IN ('REGISTERED', 'IN_PROGRESS', 'SUBMITTED', 'DISQUALIFIED', 'WITHDRAWN')),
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

CREATE TABLE tournament_answers (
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
CREATE INDEX idx_tournaments_status ON tournaments(status);
CREATE INDEX idx_tournaments_scope ON tournaments(scope);
CREATE INDEX idx_tournaments_category ON tournaments(category);
CREATE INDEX idx_tournament_part_user ON tournament_participants(user_id);
CREATE INDEX idx_tournament_part_score ON tournament_participants(tournament_id, score DESC, time_taken_seconds ASC);
