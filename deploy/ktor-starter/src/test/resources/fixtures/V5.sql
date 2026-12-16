-- Test data only.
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
