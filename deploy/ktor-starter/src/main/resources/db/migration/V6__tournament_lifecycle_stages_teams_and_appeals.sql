-- RTIQA Global: Extended Tournament Lifecycle, Multi-Stage Progression, Team Competitions & Appeals
-- Real SQL migration for PostgreSQL and H2 test compatibility

CREATE TABLE IF NOT EXISTS tournament_stages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tournament_id UUID NOT NULL REFERENCES tournaments(id) ON DELETE CASCADE,
    stage_name VARCHAR(50) NOT NULL, -- QUALIFIER, QUARTER_FINALS, SEMI_FINALS, FINALS
    stage_index INT NOT NULL,
    start_time TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    end_time TIMESTAMPTZ NOT NULL DEFAULT NOW() + INTERVAL '2 days',
    passing_score INT NOT NULL DEFAULT 50 CHECK (passing_score >= 0),
    max_qualifiers INT NOT NULL DEFAULT 32 CHECK (max_qualifiers >= 1),
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('UPCOMING', 'ACTIVE', 'EVALUATION', 'COMPLETED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_tournament_stage UNIQUE (tournament_id, stage_index)
);

CREATE TABLE IF NOT EXISTS tournament_stage_participants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    stage_id UUID NOT NULL REFERENCES tournament_stages(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    score INT NOT NULL DEFAULT 0 CHECK (score >= 0),
    time_taken_seconds INT NOT NULL DEFAULT 0 CHECK (time_taken_seconds >= 0),
    is_qualified_next BOOLEAN NOT NULL DEFAULT FALSE,
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_stage_participant UNIQUE (stage_id, user_id)
);

CREATE TABLE IF NOT EXISTS tournament_teams (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tournament_id UUID NOT NULL REFERENCES tournaments(id) ON DELETE CASCADE,
    team_name VARCHAR(150) NOT NULL,
    captain_user_id UUID NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'REGISTERED' CHECK (status IN ('REGISTERED', 'QUALIFIED', 'ELIMINATED', 'WITHDRAWN', 'DISQUALIFIED')),
    team_score INT NOT NULL DEFAULT 0 CHECK (team_score >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS tournament_team_members (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    team_id UUID NOT NULL REFERENCES tournament_teams(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'ACCEPTED' CHECK (status IN ('INVITED', 'ACCEPTED', 'REJECTED', 'WITHDRAWN')),
    joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_team_member UNIQUE (team_id, user_id)
);

CREATE TABLE IF NOT EXISTS tournament_appeals (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tournament_id UUID NOT NULL REFERENCES tournaments(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    question_id UUID REFERENCES tournament_questions(id) ON DELETE SET NULL,
    reason TEXT NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    adjusted_points INT NOT NULL DEFAULT 0,
    reviewer_notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS tournament_notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tournament_id UUID NOT NULL REFERENCES tournaments(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    title_ar VARCHAR(255) NOT NULL,
    title_en VARCHAR(255) NOT NULL,
    body_ar TEXT NOT NULL,
    body_en TEXT NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_stage_tourn_idx ON tournament_stages(tournament_id, stage_index);
CREATE INDEX IF NOT EXISTS idx_stage_part_score ON tournament_stage_participants(stage_id, score DESC, time_taken_seconds ASC);
CREATE INDEX IF NOT EXISTS idx_team_tournament ON tournament_teams(tournament_id);
CREATE INDEX IF NOT EXISTS idx_appeals_status ON tournament_appeals(tournament_id, status);

-- Seed initial stages for existing tournaments
INSERT INTO tournament_stages (
    id, tournament_id, stage_name, stage_index, start_time, end_time, passing_score, max_qualifiers, status
) VALUES (
    '00000000-0000-0000-0004-000000000001',
    '00000000-0000-0000-0001-000000000001',
    'QUALIFIER',
    1,
    NOW() - INTERVAL '1 day',
    NOW() + INTERVAL '2 days',
    40,
    64,
    'ACTIVE'
) ON CONFLICT (tournament_id, stage_index) DO NOTHING;

INSERT INTO tournament_stages (
    id, tournament_id, stage_name, stage_index, start_time, end_time, passing_score, max_qualifiers, status
) VALUES (
    '00000000-0000-0000-0004-000000000002',
    '00000000-0000-0000-0001-000000000001',
    'SEMI_FINALS',
    2,
    NOW() + INTERVAL '2 days',
    NOW() + INTERVAL '4 days',
    60,
    16,
    'UPCOMING'
) ON CONFLICT (tournament_id, stage_index) DO NOTHING;

INSERT INTO tournament_stages (
    id, tournament_id, stage_name, stage_index, start_time, end_time, passing_score, max_qualifiers, status
) VALUES (
    '00000000-0000-0000-0004-000000000003',
    '00000000-0000-0000-0001-000000000001',
    'FINALS',
    3,
    NOW() + INTERVAL '4 days',
    NOW() + INTERVAL '6 days',
    80,
    4,
    'UPCOMING'
) ON CONFLICT (tournament_id, stage_index) DO NOTHING;
