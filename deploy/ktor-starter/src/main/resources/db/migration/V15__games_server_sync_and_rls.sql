-- Authoritative server-side brain games persistence, anti-tampering rewards & strict RLS isolation.

ALTER TABLE profiles
    ADD COLUMN IF NOT EXISTS coins INT NOT NULL DEFAULT 0 CHECK (coins >= 0);

ALTER TABLE user_game_records
    ADD COLUMN session_id VARCHAR(64),
    ADD COLUMN age_group VARCHAR(32) NOT NULL DEFAULT 'JUNIORS',
    ADD COLUMN max_score INT NOT NULL DEFAULT 1000,
    ADD COLUMN correct_count INT NOT NULL DEFAULT 0,
    ADD COLUMN total_count INT NOT NULL DEFAULT 1,
    ADD COLUMN mistakes_count INT NOT NULL DEFAULT 0,
    ADD COLUMN duration_seconds INT NOT NULL DEFAULT 0,
    ADD COLUMN combo_peak INT NOT NULL DEFAULT 0,
    ADD COLUMN accuracy_percent INT NOT NULL DEFAULT 0,
    ADD COLUMN coins_earned INT NOT NULL DEFAULT 0,
    ADD COLUMN day_key_utc DATE NOT NULL DEFAULT (NOW() AT TIME ZONE 'UTC')::date,
    ADD COLUMN played_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD COLUMN is_verified BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN record_type VARCHAR(32) NOT NULL DEFAULT 'TRAINING';

UPDATE user_game_records
SET session_id = COALESCE(session_id, id::text),
    day_key_utc = (created_at AT TIME ZONE 'UTC')::date,
    played_at = created_at,
    is_verified = TRUE,
    record_type = 'VERIFIED_ACHIEVEMENT'
WHERE session_id IS NULL;

ALTER TABLE user_game_records
    ALTER COLUMN session_id SET NOT NULL;

ALTER TABLE user_game_records
    ADD CONSTRAINT valid_game_session_id CHECK (char_length(session_id) BETWEEN 8 AND 64 AND session_id ~ '^[A-Za-z0-9_-]+$'),
    ADD CONSTRAINT valid_game_type CHECK (game_type IN ('MATH_SPEED','MEMORY_MATRIX','LOGIC_PUZZLE','WORD_VOCAB','SCIENCE_TRIVIA')),
    ADD CONSTRAINT valid_game_difficulty CHECK (difficulty IN ('EASY','MEDIUM','HARD','EXPERT')),
    ADD CONSTRAINT valid_game_age_group CHECK (age_group IN ('KIDS','JUNIORS','TEENS_ADULTS')),
    ADD CONSTRAINT valid_game_scores CHECK (max_score = 1000 AND score BETWEEN 0 AND 1000),
    ADD CONSTRAINT valid_game_record_type CHECK (record_type IN ('TRAINING', 'VERIFIED_ACHIEVEMENT')),
    ADD CONSTRAINT valid_game_counts CHECK (
        total_count BETWEEN 1 AND 100
        AND correct_count BETWEEN 0 AND total_count
        AND mistakes_count BETWEEN 0 AND 500
        AND duration_seconds BETWEEN 0 AND 7200
        AND combo_peak BETWEEN 0 AND total_count
        AND accuracy_percent BETWEEN 0 AND 100
    ),
    ADD CONSTRAINT valid_game_rewards CHECK (xp_earned BETWEEN 0 AND 180 AND coins_earned BETWEEN 0 AND 20),
    ADD CONSTRAINT unique_user_game_session UNIQUE (user_id, session_id);

CREATE INDEX idx_user_game_records_user_day ON user_game_records(user_id, day_key_utc, game_type);
CREATE INDEX idx_user_game_records_user_played ON user_game_records(user_id, played_at DESC);
CREATE INDEX idx_user_game_records_verified ON user_game_records(user_id, is_verified, record_type);

ALTER TABLE user_game_records ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON user_game_records FROM PUBLIC, rtiqa_runtime;
GRANT SELECT ON user_game_records TO rtiqa_runtime;

CREATE POLICY own_game_records_select ON user_game_records
    FOR SELECT TO rtiqa_runtime
    USING (user_id = (SELECT actor()));

-- Authoritative server scoring & reward attribution for the current transaction actor only.
-- Client-supplied scores/XP/coins are never accepted; daily cap & diminishing returns are locked per user.
-- Distinguishes between verified competitive achievements and unverified local training sessions.
CREATE FUNCTION record_verified_game_session(
    p_session_id text,
    p_game_type text,
    p_difficulty text,
    p_age_group text,
    p_correct_count integer,
    p_total_count integer,
    p_mistakes_count integer,
    p_duration_seconds integer,
    p_combo_peak integer,
    p_played_at timestamptz,
    p_is_verified boolean DEFAULT true,
    p_record_type text DEFAULT 'VERIFIED_ACHIEVEMENT'
) RETURNS TABLE (
    session_id text,
    newly_recorded boolean,
    score integer,
    max_score integer,
    accuracy_percent integer,
    xp_earned integer,
    coins_earned integer,
    cap_reached_today boolean,
    diminished_reward_applied boolean,
    day_key_utc text,
    played_at_ms bigint,
    total_xp integer,
    total_coins integer,
    today_game_xp integer,
    is_verified boolean,
    record_type text
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, mobile, pg_temp
AS $$
DECLARE
    v_user_id uuid := mobile.actor();
    v_now timestamptz := clock_timestamp();
    v_day_key date := (v_now AT TIME ZONE 'UTC')::date;
    v_played_at timestamptz;
    v_total_xp integer := 0;
    v_total_coins integer := 0;
    v_today_xp integer := 0;
    v_today_same_game integer := 0;
    v_score integer := 0;
    v_max_score integer := 1000;
    v_accuracy integer := 0;
    v_xp integer := 0;
    v_coins integer := 0;
    v_cap_reached boolean := false;
    v_diminished boolean := false;
    v_is_verified boolean := COALESCE(p_is_verified, false);
    v_record_type text := CASE WHEN COALESCE(p_is_verified, false) AND p_record_type = 'VERIFIED_ACHIEVEMENT' THEN 'VERIFIED_ACHIEVEMENT' ELSE 'TRAINING' END;
    v_effective_attempts integer;
    v_accuracy_ratio numeric;
    v_completion_ratio numeric;
    v_combo integer;
    v_combo_bonus integer;
    v_time_bonus integer;
    v_base_per_correct integer;
    v_diff_mult numeric;
    v_base_xp numeric;
    v_acc_factor numeric;
    v_streak_bonus integer;
    v_computed_xp integer;
    v_remaining integer;
    v_inserted_id uuid;
    v_existing record;
BEGIN
    IF v_user_id IS NULL THEN
        RAISE EXCEPTION 'Unauthenticated actor' USING ERRCODE = '42501';
    END IF;

    IF p_session_id IS NULL OR char_length(p_session_id) NOT BETWEEN 8 AND 64 OR p_session_id !~ '^[A-Za-z0-9_-]+$' THEN
        RAISE EXCEPTION 'Invalid session_id' USING ERRCODE = '22023';
    END IF;
    IF p_game_type NOT IN ('MATH_SPEED','MEMORY_MATRIX','LOGIC_PUZZLE','WORD_VOCAB','SCIENCE_TRIVIA') THEN
        RAISE EXCEPTION 'Invalid game_type' USING ERRCODE = '22023';
    END IF;
    IF p_difficulty NOT IN ('EASY','MEDIUM','HARD','EXPERT') THEN
        RAISE EXCEPTION 'Invalid difficulty' USING ERRCODE = '22023';
    END IF;
    IF p_age_group NOT IN ('KIDS','JUNIORS','TEENS_ADULTS') THEN
        RAISE EXCEPTION 'Invalid age_group' USING ERRCODE = '22023';
    END IF;
    IF p_record_type NOT IN ('TRAINING','VERIFIED_ACHIEVEMENT') THEN
        RAISE EXCEPTION 'Invalid record_type' USING ERRCODE = '22023';
    END IF;
    IF p_total_count IS NULL OR p_total_count NOT BETWEEN 1 AND 100 THEN
        RAISE EXCEPTION 'Invalid total_count' USING ERRCODE = '22023';
    END IF;
    IF p_correct_count IS NULL OR p_correct_count NOT BETWEEN 0 AND p_total_count THEN
        RAISE EXCEPTION 'Invalid correct_count' USING ERRCODE = '22023';
    END IF;
    IF p_mistakes_count IS NULL OR p_mistakes_count NOT BETWEEN 0 AND 500 THEN
        RAISE EXCEPTION 'Invalid mistakes_count' USING ERRCODE = '22023';
    END IF;
    IF p_duration_seconds IS NULL OR p_duration_seconds NOT BETWEEN 0 AND 7200 THEN
        RAISE EXCEPTION 'Invalid duration_seconds' USING ERRCODE = '22023';
    END IF;
    IF p_combo_peak IS NULL OR p_combo_peak NOT BETWEEN 0 AND p_correct_count THEN
        RAISE EXCEPTION 'Invalid combo_peak' USING ERRCODE = '22023';
    END IF;

    -- Serialize concurrent submissions for this user so the daily XP cap and coin balance stay atomic.
    SELECT p.level_xp, p.coins
    INTO v_total_xp, v_total_coins
    FROM mobile.profiles p
    WHERE p.id = v_user_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Profile not found for actor' USING ERRCODE = '23503';
    END IF;

    v_played_at := LEAST(GREATEST(COALESCE(p_played_at, v_now), v_now - INTERVAL '14 days'), v_now + INTERVAL '2 minutes');

    SELECT r.score, r.max_score, r.accuracy_percent, r.xp_earned, r.coins_earned, r.day_key_utc, r.played_at, r.is_verified, r.record_type
    INTO v_existing
    FROM mobile.user_game_records r
    WHERE r.user_id = v_user_id AND r.session_id = p_session_id;

    IF FOUND THEN
        SELECT COALESCE(SUM(r2.xp_earned), 0)
        INTO v_today_xp
        FROM mobile.user_game_records r2
        WHERE r2.user_id = v_user_id AND r2.day_key_utc = v_day_key;

        RETURN QUERY SELECT
            p_session_id,
            false,
            v_existing.score,
            v_existing.max_score,
            v_existing.accuracy_percent,
            v_existing.xp_earned,
            v_existing.coins_earned,
            (v_today_xp >= 600),
            false,
            to_char(v_existing.day_key_utc, 'YYYY-MM-DD'),
            (EXTRACT(EPOCH FROM v_existing.played_at) * 1000)::bigint,
            v_total_xp,
            v_total_coins,
            v_today_xp,
            v_existing.is_verified,
            v_existing.record_type::text;
        RETURN;
    END IF;

    SELECT COALESCE(SUM(r.xp_earned), 0)
    INTO v_today_xp
    FROM mobile.user_game_records r
    WHERE r.user_id = v_user_id AND r.day_key_utc = v_day_key;

    SELECT COUNT(*)
    INTO v_today_same_game
    FROM mobile.user_game_records r
    WHERE r.user_id = v_user_id AND r.day_key_utc = v_day_key AND r.game_type = p_game_type AND r.is_verified = TRUE;

    IF p_correct_count = 0 THEN
        v_score := 0;
        v_accuracy := 0;
        v_xp := 0;
        v_coins := 0;
        v_cap_reached := (v_today_xp >= 600);
        v_diminished := false;
    ELSE
        v_effective_attempts := p_total_count + p_mistakes_count;
        v_accuracy_ratio := p_correct_count::numeric / v_effective_attempts::numeric;
        v_accuracy := LEAST(GREATEST(FLOOR(v_accuracy_ratio * 100.0 + 0.5)::int, 0), 100);
        v_completion_ratio := p_correct_count::numeric / p_total_count::numeric;
        v_combo := LEAST(GREATEST(p_combo_peak, 0), p_correct_count);
        v_combo_bonus := FLOOR((v_combo::numeric / p_total_count::numeric) * 150.0 + 0.5)::int;

        IF p_duration_seconds >= 3 AND v_completion_ratio >= 0.5 THEN
            v_time_bonus := FLOOR((LEAST(GREATEST(90 - p_duration_seconds, 0), 60)::numeric * 2.5) + 0.5)::int;
        ELSE
            v_time_bonus := 0;
        END IF;

        v_score := LEAST(GREATEST(FLOOR((v_completion_ratio * 550.0) + (v_accuracy_ratio * 150.0) + v_combo_bonus + v_time_bonus + 0.5)::int, 0), 1000);

        IF p_duration_seconds < 3 AND p_total_count > 1 THEN
            v_xp := 0;
            v_coins := 0;
            v_cap_reached := (v_today_xp >= 600);
            v_diminished := false;
            v_is_verified := false;
            v_record_type := 'TRAINING';
        ELSIF v_record_type = 'TRAINING' THEN
            -- Unverified training mode grants small training XP only, never coins
            v_remaining := GREATEST(600 - GREATEST(v_today_xp, 0), 0);
            v_xp := LEAST(5, v_remaining);
            v_coins := 0;
            v_cap_reached := (v_remaining = 0);
            v_diminished := false;
        ELSE
            v_base_per_correct := CASE p_difficulty
                WHEN 'EASY' THEN 12
                WHEN 'MEDIUM' THEN 15
                WHEN 'HARD' THEN 18
                WHEN 'EXPERT' THEN 22
            END;
            v_diff_mult := CASE p_difficulty
                WHEN 'EASY' THEN 1.0
                WHEN 'MEDIUM' THEN 1.4
                WHEN 'HARD' THEN 1.8
                WHEN 'EXPERT' THEN 2.2
            END;
            v_base_xp := p_correct_count::numeric * v_base_per_correct::numeric * v_diff_mult;
            v_acc_factor := 0.65 + (0.35 * v_accuracy_ratio);
            v_streak_bonus := CASE WHEN v_combo >= 3 THEN v_combo * 2 ELSE 0 END;
            v_computed_xp := LEAST(GREATEST(FLOOR((v_base_xp * v_acc_factor) + v_streak_bonus + 0.5)::int, 0), 180);

            v_diminished := (v_today_same_game >= 5);
            IF v_diminished THEN
                v_computed_xp := GREATEST(FLOOR(v_computed_xp::numeric * 0.25 + 0.5)::int, 5);
            END IF;

            v_remaining := GREATEST(600 - GREATEST(v_today_xp, 0), 0);
            v_xp := LEAST(v_computed_xp, v_remaining);
            v_cap_reached := (v_remaining = 0) OR (v_today_xp + v_xp >= 600);

            v_coins := CASE
                WHEN v_xp <= 0 THEN 0
                WHEN v_diminished THEN 1
                WHEN v_accuracy >= 85 AND v_completion_ratio >= 0.8 THEN 8
                WHEN v_completion_ratio >= 0.5 THEN 5
                ELSE 2
            END;
        END IF;
    END IF;

    INSERT INTO mobile.user_game_records (
        user_id, session_id, game_type, difficulty, age_group,
        score, max_score, correct_count, total_count, mistakes_count,
        duration_seconds, combo_peak, accuracy_percent, xp_earned, coins_earned,
        day_key_utc, played_at, is_verified, record_type
    ) VALUES (
        v_user_id, p_session_id, p_game_type, p_difficulty, p_age_group,
        v_score, v_max_score, p_correct_count, p_total_count, p_mistakes_count,
        p_duration_seconds, p_combo_peak, v_accuracy, v_xp, v_coins,
        v_day_key, v_played_at, v_is_verified, v_record_type
    )
    ON CONFLICT ON CONSTRAINT unique_user_game_session DO NOTHING
    RETURNING id INTO v_inserted_id;

    IF v_inserted_id IS NOT NULL THEN
        IF v_xp > 0 OR v_coins > 0 THEN
            UPDATE mobile.profiles
            SET level_xp = level_xp + v_xp,
                coins = coins + v_coins
            WHERE id = v_user_id
            RETURNING level_xp, coins INTO v_total_xp, v_total_coins;
        END IF;
        v_today_xp := v_today_xp + v_xp;
    END IF;

    RETURN QUERY SELECT
        p_session_id,
        (v_inserted_id IS NOT NULL),
        v_score,
        v_max_score,
        v_accuracy,
        v_xp,
        v_coins,
        v_cap_reached,
        v_diminished,
        to_char(v_day_key, 'YYYY-MM-DD'),
        (EXTRACT(EPOCH FROM v_played_at) * 1000)::bigint,
        v_total_xp,
        v_total_coins,
        v_today_xp,
        v_is_verified,
        v_record_type;
END $$;

REVOKE ALL ON FUNCTION record_verified_game_session(text,text,text,text,integer,integer,integer,integer,integer,timestamptz,boolean,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION record_verified_game_session(text,text,text,text,integer,integer,integer,integer,integer,timestamptz,boolean,text) TO rtiqa_runtime;
