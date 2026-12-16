-- Test data only.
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
