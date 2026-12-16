-- PostgreSQL 17 security-invoker views keep grants and RLS of the caller.
CREATE VIEW localized_courses WITH (security_invoker=true) AS
 SELECT c.id,c.organization_id,coalesce(t.title,c.title) AS title,
        coalesce(t.description,c.description) AS description,
        c.category,c.level,c.duration_minutes,c.icon_url,c.created_at,
        c.discipline,c.target_age_group,c.content_status,c.is_offline_downloadable
 FROM courses c JOIN organizations o ON o.id=c.organization_id
 LEFT JOIN LATERAL (
    SELECT x.title,x.description FROM unnest(ARRAY[
       nullif(current_setting('app.locale',true),''),
       split_part(current_setting('app.locale',true),'-',1),
       o.default_locale::text]) WITH ORDINALITY AS requested(tag,priority)
    JOIN course_translations x ON x.course_id=c.id AND x.locale=requested.tag
    ORDER BY requested.priority LIMIT 1
 ) t ON true;
CREATE VIEW localized_lessons WITH (security_invoker=true) AS
 SELECT l.id,l.course_id,coalesce(t.title,l.title) AS title,coalesce(t.content,l.content) AS content,
        l.module_order,l.audio_url,l.estimated_minutes,l.created_at
 FROM lessons l JOIN courses c ON c.id=l.course_id JOIN organizations o ON o.id=c.organization_id
 LEFT JOIN LATERAL (
    SELECT x.title,x.content FROM unnest(ARRAY[
       nullif(current_setting('app.locale',true),''),
       split_part(current_setting('app.locale',true),'-',1),
       o.default_locale::text]) WITH ORDINALITY AS requested(tag,priority)
    JOIN lesson_translations x ON x.lesson_id=l.id AND x.locale=requested.tag
    ORDER BY requested.priority LIMIT 1
 ) t ON true;
GRANT SELECT ON localized_courses,localized_lessons TO rtiqa_runtime;
