-- Preserve bilingual clients while resolving additional locales in the database.
CREATE FUNCTION requested_locales() RETURNS text[] LANGUAGE sql STABLE AS $$
 SELECT ARRAY[nullif(current_setting('app.locale',true),''),
 split_part(current_setting('app.locale',true),'-',1)]
$$;
REVOKE ALL ON FUNCTION requested_locales() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION requested_locales() TO rtiqa_runtime;
CREATE TABLE learning_paths_translations (
 parent_id uuid REFERENCES learning_paths ON DELETE CASCADE, locale locale_tag,
 title text NOT NULL CHECK (btrim(title)<>''), description text NOT NULL CHECK (btrim(description)<>''), PRIMARY KEY(parent_id,locale)
);
ALTER TABLE learning_paths_translations ENABLE ROW LEVEL SECURITY;
CREATE POLICY visible ON learning_paths_translations FOR SELECT TO rtiqa_runtime
 USING (parent_id IN (SELECT id FROM learning_paths));
CREATE VIEW localized_learning_paths WITH (security_invoker=true) AS
 SELECT b.id,b.organization_id,b.target_discipline,b.target_level,b.target_age_group,b.total_courses,b.estimated_total_hours,b.icon_name,b.status,b.created_at,
        coalesce(t.title,b.title_ar) AS title_ar,
        coalesce(t.title,b.title_en) AS title_en,
        coalesce(t.description,b.description_ar) AS description_ar,
        coalesce(t.description,b.description_en) AS description_en
 FROM learning_paths b LEFT JOIN LATERAL (
  SELECT x.* FROM learning_paths_translations x WHERE x.parent_id=b.id AND x.locale=ANY(requested_locales())
  ORDER BY array_position(requested_locales(),x.locale::text) LIMIT 1
 ) t ON true;
GRANT SELECT ON learning_paths_translations,localized_learning_paths TO rtiqa_runtime;
CREATE TABLE skills_mastery_translations (
 parent_id uuid REFERENCES skills_mastery ON DELETE CASCADE, locale locale_tag,
 skill_name text NOT NULL CHECK (btrim(skill_name)<>''), PRIMARY KEY(parent_id,locale)
);
ALTER TABLE skills_mastery_translations ENABLE ROW LEVEL SECURITY;
CREATE POLICY visible ON skills_mastery_translations FOR SELECT TO rtiqa_runtime
 USING (parent_id IN (SELECT id FROM skills_mastery));
CREATE VIEW localized_skills_mastery WITH (security_invoker=true) AS
 SELECT b.id,b.skill_code,b.discipline,b.mastery_score,b.user_id,
        coalesce(t.skill_name,b.skill_name_ar) AS skill_name_ar,
        coalesce(t.skill_name,b.skill_name_en) AS skill_name_en
 FROM skills_mastery b LEFT JOIN LATERAL (
  SELECT x.* FROM skills_mastery_translations x WHERE x.parent_id=b.id AND x.locale=ANY(requested_locales())
  ORDER BY array_position(requested_locales(),x.locale::text) LIMIT 1
 ) t ON true;
GRANT SELECT ON skills_mastery_translations,localized_skills_mastery TO rtiqa_runtime;
CREATE TABLE tournaments_translations (
 parent_id uuid REFERENCES tournaments ON DELETE CASCADE, locale locale_tag,
 title text NOT NULL CHECK (btrim(title)<>''), description text NOT NULL CHECK (btrim(description)<>''), PRIMARY KEY(parent_id,locale)
);
ALTER TABLE tournaments_translations ENABLE ROW LEVEL SECURITY;
CREATE POLICY visible ON tournaments_translations FOR SELECT TO rtiqa_runtime
 USING (parent_id IN (SELECT id FROM tournaments));
CREATE VIEW localized_tournaments WITH (security_invoker=true) AS
 SELECT b.id,b.slug,b.scope,b.category,b.age_group,b.status,b.start_time,b.end_time,b.duration_minutes,b.total_questions,b.reward_xp,b.reward_coins,b.badge_id,b.requires_parent_consent,
        coalesce(t.title,b.title_ar) AS title_ar,
        coalesce(t.title,b.title_en) AS title_en,
        coalesce(t.description,b.description_ar) AS description_ar,
        coalesce(t.description,b.description_en) AS description_en
 FROM tournaments b LEFT JOIN LATERAL (
  SELECT x.* FROM tournaments_translations x WHERE x.parent_id=b.id AND x.locale=ANY(requested_locales())
  ORDER BY array_position(requested_locales(),x.locale::text) LIMIT 1
 ) t ON true;
GRANT SELECT ON tournaments_translations,localized_tournaments TO rtiqa_runtime;
CREATE TABLE tournament_questions_translations (
 parent_id uuid REFERENCES tournament_questions ON DELETE CASCADE, locale locale_tag,
 prompt text NOT NULL CHECK (btrim(prompt)<>''), options text NOT NULL CHECK (btrim(options)<>''), CHECK (jsonb_typeof(options::jsonb)='array' AND jsonb_array_length(options::jsonb)>=2), PRIMARY KEY(parent_id,locale)
);
ALTER TABLE tournament_questions_translations ENABLE ROW LEVEL SECURITY;
CREATE POLICY visible ON tournament_questions_translations FOR SELECT TO rtiqa_runtime
 USING (parent_id IN (SELECT id FROM tournament_questions));
CREATE VIEW localized_tournament_questions WITH (security_invoker=true) AS
 SELECT b.id,b.tournament_id,b.question_index,b.points,
        coalesce(t.prompt,b.prompt_ar) AS prompt_ar,
        coalesce(t.prompt,b.prompt_en) AS prompt_en,
        coalesce(t.options,b.options_ar) AS options_ar,
        coalesce(t.options,b.options_en) AS options_en
 FROM tournament_questions b LEFT JOIN LATERAL (
  SELECT x.* FROM tournament_questions_translations x WHERE x.parent_id=b.id AND x.locale=ANY(requested_locales())
  ORDER BY array_position(requested_locales(),x.locale::text) LIMIT 1
 ) t ON true;
GRANT SELECT ON tournament_questions_translations,localized_tournament_questions TO rtiqa_runtime;
