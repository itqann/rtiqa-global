-- A single launch edition. The operator sets the competition dates before publication.
INSERT INTO tournaments (
    id, slug, title_ar, title_en, description_ar, description_en, scope, category, age_group,
    status, duration_minutes, total_questions, reward_xp, reward_coins, badge_id, requires_parent_consent
) VALUES (
    '74ca370d-1683-4097-adac-d779593940c1', 'logic-cup', 'كأس المنطق', 'Logic Cup',
    'تحدٍّ فردي عالمي في الأنماط والاستدلال وحل المشكلات.',
    'A global individual challenge in patterns, reasoning, and problem solving.',
    'GLOBAL', 'SCIENCE_LOGIC', 'ALL', 'DRAFT', 15, 10, 0, 0, NULL, true
);

INSERT INTO tournament_questions (
    tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en,
    correct_option_index, points
)
SELECT '74ca370d-1683-4097-adac-d779593940c1', q.*
FROM (VALUES
    (1, 'ما العدد التالي؟ ٣، ٦، ١٢، ٢٤', 'What comes next? 3, 6, 12, 24',
        '["٢٧","٣٦","٤٨","٥٤"]', '["27","36","48","54"]', 2, 10),
    (2, 'كل المربعات مستطيلات. الشكل أ مربع. ما الذي نعرفه يقينًا؟',
        'All squares are rectangles. Shape A is a square. What must be true?',
        '["الشكل أ دائرة","الشكل أ مستطيل","كل المستطيلات مربعات","الشكل أ بلا أضلاع"]',
        '["A is a circle","A is a rectangle","All rectangles are squares","A has no sides"]', 1, 10),
    (3, 'ليلى قبل سامر في الطابور، وسامر قبل نور. من في الوسط بين الثلاثة؟',
        'Layla is ahead of Sam in line, and Sam is ahead of Noor. Who is in the middle of the three?',
        '["ليلى","نور","لا يمكن تحديده","سامر"]', '["Layla","Noor","It cannot be determined","Sam"]', 3, 10),
    (4, 'في كيس ٣ كرات حمراء وكرتان زرقاوان. ما أقل عدد تسحبه دون نظر لتضمن كرتين من اللون نفسه؟',
        'A bag has 3 red balls and 2 blue balls. What is the fewest you must draw blindly to guarantee two of the same color?',
        '["٣","٢","٤","٥"]', '["3","2","4","5"]', 0, 10),
    (5, 'تتكرر الأشكال بهذا الترتيب: دائرة، مثلث، مربع. ما الشكل الثامن؟',
        'The shapes repeat in this order: circle, triangle, square. What is the eighth shape?',
        '["دائرة","مربع","مثلث","مستطيل"]', '["Circle","Square","Triangle","Rectangle"]', 2, 10),
    (6, 'إذا كان المصباح يعمل فإن الغرفة مضاءة. الغرفة غير مضاءة. ما الاستنتاج الذي يلزم؟',
        'If the lamp is working, the room is lit. The room is unlit. What must follow?',
        '["المصباح يعمل","المصباح لا يعمل","الغرفة مضاءة","لا يمكن استنتاج شيء عن المصباح"]',
        '["The lamp is working","The lamp is not working","The room is lit","Nothing follows about the lamp"]', 1, 10),
    (7, 'عدد أكبر من ٢٠ وأصغر من ٣٠، زوجي ويقبل القسمة على ٣. ما هو؟',
        'A number is greater than 20 and less than 30, even, and divisible by 3. What is it?',
        '["٢١","٢٢","٢٧","٢٤"]', '["21","22","27","24"]', 3, 10),
    (8, 'في شبكة مربعات، تنتقل خطوة واحدة يمينًا أو خطوة واحدة إلى أعلى في كل حركة. كم مسارًا مختلفًا يتكون من خطوتين يمينًا وخطوة إلى أعلى؟',
        'On a square grid, each move is one step right or one step up. How many different paths use two right steps and one up step?',
        '["٣","٢","٤","٦"]', '["3","2","4","6"]', 0, 10),
    (9, 'تحتوي ثلاثة صناديق على تفاح فقط، أو برتقال فقط، أو النوعين. كل الملصقات خاطئة. من أي صندوق تسحب ثمرة واحدة لتعرف محتويات الصناديق الثلاثة؟',
        'Three boxes contain apples only, oranges only, or both. Every label is wrong. Which box should you draw one fruit from to identify all three contents?',
        '["المكتوب عليه تفاح","المكتوب عليه برتقال","المكتوب عليه النوعان","لا يمكن بثمرة واحدة"]',
        '["Labeled apples","Labeled oranges","Labeled both","One fruit is insufficient"]', 2, 10),
    (10, 'إذا بدأ النمط بـ ٢ وكانت كل زيادة أكبر من سابقتها بواحد، فأكمل: ٢، ٤، ٧، ١١، ؟',
        'Starting at 2, each increase is one greater than the last. Complete the pattern: 2, 4, 7, 11, ?',
        '["١٤","١٦","١٥","١٧"]', '["14","16","15","17"]', 1, 10)
) AS q(question_index,prompt_ar,prompt_en,options_ar,options_en,correct_option_index,points);

ALTER TABLE tournaments ADD COLUMN results_finalized_at timestamptz;
ALTER TABLE tournament_participants ADD COLUMN attempt_deadline timestamptz;
CREATE INDEX logic_cup_final_standings ON tournament_participants(tournament_id, leaderboard_rank, id)
    WHERE leaderboard_rank IS NOT NULL;

-- Keep answer keys, other entries, and writing privileges behind narrow actor-bound functions.
REVOKE SELECT(id,tournament_id,question_index,prompt_ar,prompt_en,options_ar,options_en,points)
    ON tournament_questions FROM rtiqa_runtime;
REVOKE SELECT ON tournament_participants, tournament_stages FROM rtiqa_runtime;

CREATE FUNCTION logic_cup_entry(action text, answers jsonb DEFAULT NULL) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, mobile, pg_temp AS $$
DECLARE
    uid uuid := mobile.actor();
    cup mobile.tournaments%ROWTYPE;
    entry mobile.tournament_participants%ROWTYPE;
    ts timestamptz;
    n integer;
BEGIN
    IF uid IS NULL OR NOT EXISTS (SELECT FROM mobile.profiles WHERE id = uid) THEN
        RETURN 'SIGN_IN';
    END IF;
    IF action IS NULL OR action NOT IN ('register', 'start', 'submit') THEN RETURN 'INVALID'; END IF;
    SELECT * INTO cup FROM mobile.tournaments WHERE slug = 'logic-cup' AND status <> 'DRAFT' FOR SHARE;
    IF NOT FOUND THEN RETURN 'UNAVAILABLE'; END IF;
    IF mobile.clearance() IS NULL THEN RETURN 'CONSENT_REQUIRED'; END IF;
    IF action = 'register' THEN
        IF clock_timestamp() > cup.end_time - make_interval(mins => cup.duration_minutes) THEN
            RETURN CASE WHEN EXISTS (
                SELECT FROM mobile.tournament_participants WHERE tournament_id = cup.id AND user_id = uid
            ) THEN 'OK' ELSE 'CLOSED' END;
        END IF;
        INSERT INTO mobile.tournament_participants (tournament_id, user_id)
        VALUES (cup.id, uid) ON CONFLICT (tournament_id, user_id) DO NOTHING;
        RETURN 'OK';
    END IF;
    SELECT * INTO entry FROM mobile.tournament_participants
        WHERE tournament_id = cup.id AND user_id = uid FOR UPDATE;
    IF NOT FOUND THEN RETURN 'NOT_REGISTERED'; END IF;
    IF entry.status = 'SUBMITTED' THEN RETURN 'OK'; END IF;
    ts := clock_timestamp();
    IF ts < cup.start_time THEN RETURN 'NOT_STARTED'; END IF;
    IF ts >= cup.end_time OR ts >= entry.attempt_deadline THEN RETURN 'EXPIRED'; END IF;
    IF action = 'start' AND entry.status = 'REGISTERED' THEN
        IF (SELECT count(*) FROM mobile.tournament_questions WHERE tournament_id = cup.id) <> cup.total_questions THEN
            RETURN 'UNAVAILABLE';
        END IF;
        -- Every participant receives the full window. New attempts close before the event ends.
        IF ts + make_interval(mins => cup.duration_minutes) > cup.end_time THEN RETURN 'CLOSED'; END IF;
        UPDATE mobile.tournament_participants SET status = 'IN_PROGRESS', start_time = ts,
            attempt_deadline = ts + make_interval(mins => cup.duration_minutes) WHERE id = entry.id;
        RETURN 'OK';
    END IF;
    IF entry.status <> 'IN_PROGRESS' OR entry.attempt_deadline IS NULL THEN RETURN 'NOT_STARTED'; END IF;
    IF action = 'start' THEN RETURN 'OK'; END IF;
    IF answers IS NULL OR jsonb_typeof(answers) <> 'object' THEN RETURN 'INVALID'; END IF;
    SELECT count(*) INTO n FROM jsonb_each(answers);
    IF n = 0 OR n > cup.total_questions OR EXISTS (
        SELECT FROM jsonb_each(answers) a
        LEFT JOIN mobile.tournament_questions q ON q.tournament_id = cup.id AND q.id::text = a.key
        WHERE q.id IS NULL OR a.value::text !~ '^[0-9]{1,2}$'
           OR CASE WHEN a.value::text ~ '^[0-9]{1,2}$' THEN
               a.value::text::int >= least(jsonb_array_length(q.options_ar::jsonb), jsonb_array_length(q.options_en::jsonb))
              ELSE false END
    ) THEN RETURN 'INVALID'; END IF;

    INSERT INTO mobile.tournament_answers (
        tournament_id, participant_id, question_id, selected_option_index, is_correct, points_awarded, answered_at
    )
    SELECT cup.id, entry.id, q.id, a.value::text::int, q.correct_option_index = a.value::text::int,
        CASE WHEN q.correct_option_index = a.value::text::int THEN q.points ELSE 0 END, ts
    FROM jsonb_each(answers) a JOIN mobile.tournament_questions q ON q.tournament_id = cup.id AND q.id::text = a.key;

    UPDATE mobile.tournament_participants SET status = 'SUBMITTED', end_time = ts,
        time_taken_seconds = floor(extract(epoch FROM ts - entry.start_time)),
        score = (SELECT coalesce(sum(points_awarded), 0) FROM mobile.tournament_answers WHERE participant_id = entry.id),
        correct_answers = (SELECT count(*) FROM mobile.tournament_answers WHERE participant_id = entry.id AND is_correct)
    WHERE id = entry.id;
    RETURN 'OK';
END $$;

CREATE FUNCTION logic_cup_state() RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, mobile, pg_temp AS $$
DECLARE
    cup mobile.tournaments%ROWTYPE;
    entry mobile.tournament_participants%ROWTYPE;
    ts timestamptz := clock_timestamp();
    eligible boolean := mobile.clearance() IS NOT NULL;
    uid uuid := mobile.actor();
    board jsonb;
BEGIN
    SELECT * INTO cup FROM mobile.tournaments WHERE slug = 'logic-cup' AND status <> 'DRAFT';
    IF NOT FOUND THEN RETURN jsonb_build_object('status', 'UNAVAILABLE'); END IF;
    IF ts >= cup.end_time AND cup.results_finalized_at IS NULL THEN
        -- Wait for in-flight submissions, then snapshot ranks once. Ties share a place and medal.
        SELECT * INTO cup FROM mobile.tournaments WHERE id = cup.id FOR UPDATE;
        IF cup.status = 'DRAFT' THEN RETURN jsonb_build_object('status', 'UNAVAILABLE'); END IF;
        IF ts >= cup.end_time AND cup.results_finalized_at IS NULL THEN
            WITH ranked AS (
                SELECT id, rank() OVER (ORDER BY score DESC) AS place
                FROM mobile.tournament_participants WHERE tournament_id = cup.id AND status = 'SUBMITTED'
            )
            UPDATE mobile.tournament_participants p SET leaderboard_rank = ranked.place
            FROM ranked WHERE p.id = ranked.id;
            UPDATE mobile.tournaments SET results_finalized_at = clock_timestamp() WHERE id = cup.id
                RETURNING * INTO cup;
        END IF;
    END IF;
    SELECT * INTO entry FROM mobile.tournament_participants WHERE tournament_id = cup.id AND user_id = uid;
    IF cup.results_finalized_at IS NOT NULL THEN
        SELECT coalesce(jsonb_agg(jsonb_build_object(
            'rank', result.leaderboard_rank, 'number', result.number, 'score', result.score,
            'isCurrentUser', coalesce(result.user_id = uid, false)
        ) ORDER BY result.number), '[]'::jsonb) INTO board
        FROM (
            SELECT leaderboard_rank, score, user_id,
                row_number() OVER (ORDER BY leaderboard_rank, id) AS number
            FROM mobile.tournament_participants WHERE tournament_id = cup.id AND leaderboard_rank IS NOT NULL
            ORDER BY leaderboard_rank, id LIMIT 100
        ) result;
    END IF;
    RETURN jsonb_build_object(
        'id', cup.id, 'titleAr', cup.title_ar, 'titleEn', cup.title_en,
        'descriptionAr', cup.description_ar, 'descriptionEn', cup.description_en,
        'status', CASE WHEN cup.results_finalized_at IS NOT NULL THEN 'COMPLETED'
            WHEN ts < cup.start_time THEN 'UPCOMING'
            WHEN ts > cup.end_time - make_interval(mins => cup.duration_minutes) THEN 'FINISHING'
            ELSE 'ACTIVE' END,
        'eligibility', CASE WHEN uid IS NULL THEN 'SIGN_IN' WHEN eligible THEN 'OK' ELSE 'CONSENT_REQUIRED' END,
        'startsAt', floor(extract(epoch FROM cup.start_time) * 1000),
        'endsAt', floor(extract(epoch FROM cup.end_time) * 1000),
        'serverTime', floor(extract(epoch FROM clock_timestamp()) * 1000),
        'durationMinutes', cup.duration_minutes, 'totalQuestions', cup.total_questions,
        'participantStatus', CASE WHEN entry.status = 'IN_PROGRESS' AND ts >= entry.attempt_deadline THEN 'EXPIRED' ELSE entry.status END,
        'startedAt', floor(extract(epoch FROM entry.start_time) * 1000),
        'deadline', floor(extract(epoch FROM entry.attempt_deadline) * 1000),
        'submittedAt', floor(extract(epoch FROM entry.end_time) * 1000),
        'score', CASE WHEN cup.results_finalized_at IS NOT NULL AND entry.status = 'SUBMITTED' THEN entry.score END,
        'correctCount', CASE WHEN cup.results_finalized_at IS NOT NULL AND entry.status = 'SUBMITTED' THEN entry.correct_answers END,
        'rank', CASE WHEN cup.results_finalized_at IS NOT NULL THEN entry.leaderboard_rank END,
        'leaderboard', coalesce(board, '[]'::jsonb)
    );
END $$;

CREATE FUNCTION logic_cup_questions(cup_id uuid)
RETURNS TABLE (id uuid, tournament_id uuid, question_index int, prompt_ar text, prompt_en text,
               options_ar text, options_en text, points int)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, mobile, pg_temp AS $$
    SELECT q.id, q.tournament_id, q.question_index, q.prompt_ar, q.prompt_en, q.options_ar, q.options_en, q.points
    FROM mobile.tournament_questions q
    JOIN mobile.tournaments t ON t.id = q.tournament_id
    JOIN mobile.tournament_participants p ON p.tournament_id = t.id
    WHERE t.id = cup_id AND t.slug = 'logic-cup' AND t.status <> 'DRAFT'
      AND mobile.clearance() IS NOT NULL AND p.user_id = mobile.actor() AND p.status = 'IN_PROGRESS'
      AND statement_timestamp() >= t.start_time
      AND statement_timestamp() < least(t.end_time, p.attempt_deadline)
$$;

REVOKE ALL ON FUNCTION logic_cup_entry(text,jsonb), logic_cup_state(), logic_cup_questions(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION logic_cup_entry(text,jsonb), logic_cup_state(), logic_cup_questions(uuid) TO rtiqa_runtime;
