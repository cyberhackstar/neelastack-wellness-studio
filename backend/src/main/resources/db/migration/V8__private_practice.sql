ALTER TABLE practice ADD COLUMN invited varchar(160);
ALTER TABLE practice ADD CONSTRAINT private_capacity CHECK (invited IS NULL OR capacity=1);
ALTER TABLE practice DROP CONSTRAINT practice_starts_key;
CREATE UNIQUE INDEX scheduled_start ON practice(starts) WHERE NOT cancelled;
CREATE TABLE playback (
    digest text PRIMARY KEY, session_digest text NOT NULL REFERENCES student_session(digest) ON DELETE CASCADE,
    lesson bigint NOT NULL REFERENCES lesson(id) ON DELETE CASCADE, expires timestamptz NOT NULL
);
CREATE INDEX playback_expiry ON playback(expires);
