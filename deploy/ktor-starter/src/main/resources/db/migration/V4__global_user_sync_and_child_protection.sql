-- RTIQA Global: User Synchronization, Child Safety & Privacy, and Brain Games & Challenges
-- Supports GDPR/COPPA compliance, offline sync conflict resolution, and reward idempotency

-- 1. Child Safety & Minor Protection Settings
CREATE TABLE IF NOT EXISTS user_child_safety (
    user_id UUID PRIMARY KEY,
    is_child_mode BOOLEAN NOT NULL DEFAULT FALSE,
    parent_consent_verified BOOLEAN NOT NULL DEFAULT FALSE,
    max_daily_minutes INT NOT NULL DEFAULT 60 CHECK (max_daily_minutes >= 5 AND max_daily_minutes <= 480),
    content_filter_level VARCHAR(50) NOT NULL DEFAULT 'STRICT' CHECK (content_filter_level IN ('STRICT', 'STANDARD', 'OFF')),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. User Brain Games Records
CREATE TABLE IF NOT EXISTS user_game_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL,
    game_type VARCHAR(50) NOT NULL,
    difficulty VARCHAR(50) NOT NULL,
    score INT NOT NULL CHECK (score >= 0),
    xp_earned INT NOT NULL CHECK (xp_earned >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. User Challenges & Rewards Tracking (with de-duplication constraint)
CREATE TABLE IF NOT EXISTS user_challenge_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL,
    challenge_id VARCHAR(100) NOT NULL,
    current_progress INT NOT NULL DEFAULT 0 CHECK (current_progress >= 0),
    target_count INT NOT NULL DEFAULT 1 CHECK (target_count > 0),
    is_completed BOOLEAN NOT NULL DEFAULT FALSE,
    is_reward_claimed BOOLEAN NOT NULL DEFAULT FALSE,
    reset_timestamp BIGINT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_user_challenge_claim UNIQUE (user_id, challenge_id, reset_timestamp)
);

-- 4. User Cognitive Skill Nodes
CREATE TABLE IF NOT EXISTS user_skills (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL,
    skill_id VARCHAR(100) NOT NULL,
    level INT NOT NULL DEFAULT 1 CHECK (level >= 1),
    xp INT NOT NULL DEFAULT 0 CHECK (xp >= 0),
    next_level_xp INT NOT NULL DEFAULT 500 CHECK (next_level_xp > 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_user_skill UNIQUE (user_id, skill_id)
);

-- 5. User Data Exports & Audit Logs (GDPR Right to Access & Portability)
CREATE TABLE IF NOT EXISTS user_data_exports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'COMPLETED',
    export_payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Indexes for performance
CREATE INDEX IF NOT EXISTS idx_user_game_records_user ON user_game_records(user_id);
CREATE INDEX IF NOT EXISTS idx_user_challenge_user ON user_challenge_records(user_id);
CREATE INDEX IF NOT EXISTS idx_user_skills_user ON user_skills(user_id);
