-- Run as the migration owner with psql -X -f load-logic-cup.sql < private-bank.csv.
\set ON_ERROR_STOP on
\set VERBOSITY terse
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';
SET LOCAL search_path = pg_catalog, pg_temp;

DO $$
BEGIN
    IF NOT has_table_privilege('mobile.tournament_questions', 'INSERT')
        OR NOT has_table_privilege('mobile.tournament_questions', 'DELETE')
        OR NOT EXISTS (
            SELECT FROM mobile.schema_history WHERE version = 19 AND filename = 'V19__logic_cup.sql'
        ) THEN
        RAISE EXCEPTION 'Logic Cup import requires the V19 migration owner';
    END IF;
END $$;

CREATE TEMP TABLE logic_cup_import (
    question_index int PRIMARY KEY,
    prompt_ar text NOT NULL CHECK (btrim(prompt_ar) <> ''),
    prompt_en text NOT NULL CHECK (btrim(prompt_en) <> ''),
    options_ar jsonb NOT NULL CHECK (jsonb_array_length(options_ar) = 4),
    options_en jsonb NOT NULL CHECK (jsonb_array_length(options_en) = 4),
    correct_option_index int NOT NULL CHECK (correct_option_index BETWEEN 0 AND 3)
) ON COMMIT DROP;

\copy logic_cup_import FROM PSTDIN WITH (FORMAT csv, HEADER MATCH, ENCODING 'UTF8')

DO $$
DECLARE
    cup mobile.tournaments%ROWTYPE;
BEGIN
    SELECT * INTO cup FROM mobile.tournaments WHERE slug = 'logic-cup' FOR UPDATE;
    IF NOT FOUND OR cup.status <> 'DRAFT'
        OR EXISTS (SELECT FROM mobile.tournament_participants WHERE tournament_id = cup.id) THEN
        RAISE EXCEPTION 'Only the unpublished Logic Cup can be loaded';
    END IF;

    IF (SELECT count(*) FROM pg_temp.logic_cup_import) <> cup.total_questions
        OR EXISTS (
            SELECT FROM pg_temp.logic_cup_import WHERE question_index NOT BETWEEN 1 AND cup.total_questions
        )
        OR EXISTS (
            SELECT FROM pg_temp.logic_cup_import q
            CROSS JOIN LATERAL (VALUES (q.options_ar), (q.options_en)) AS localized(options)
            CROSS JOIN LATERAL jsonb_array_elements(localized.options) AS choice(value)
            WHERE jsonb_typeof(choice.value) <> 'string' OR btrim(choice.value #>> '{}') = ''
        )
        OR EXISTS (
            SELECT FROM pg_temp.logic_cup_import q
            WHERE (SELECT count(DISTINCT btrim(value)) FROM jsonb_array_elements_text(q.options_ar)) <> 4
               OR (SELECT count(DISTINCT btrim(value)) FROM jsonb_array_elements_text(q.options_en)) <> 4
        ) THEN
        RAISE EXCEPTION 'Invalid Logic Cup bank: check count, numbering, languages and choices';
    END IF;

    DELETE FROM mobile.tournament_questions WHERE tournament_id = cup.id;
    INSERT INTO mobile.tournament_questions (
        tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, points
    )
    SELECT cup.id, question_index, prompt_ar, prompt_en, options_ar::text, options_en::text, correct_option_index, 10
    FROM pg_temp.logic_cup_import;
END $$;

COMMIT;
