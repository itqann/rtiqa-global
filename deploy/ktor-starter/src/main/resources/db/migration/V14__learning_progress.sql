-- Self-reported progress is monotone and never authorizes grades, XP or rewards.
ALTER TABLE progress_records ADD fraction double precision NOT NULL DEFAULT 0;
UPDATE progress_records SET fraction=1 WHERE completed;
ALTER TABLE progress_records ADD CONSTRAINT valid_fraction
 CHECK (fraction BETWEEN 0 AND 1 AND completed=(fraction=1));
REVOKE INSERT ON progress_records FROM rtiqa_runtime;
REVOKE UPDATE(score) ON progress_records FROM rtiqa_runtime;
GRANT INSERT(id,user_id,lesson_id,completed,fraction,updated_at), UPDATE(fraction)
 ON progress_records TO rtiqa_runtime;
