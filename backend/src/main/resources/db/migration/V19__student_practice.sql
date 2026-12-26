CREATE TABLE student_plan(
 email text PRIMARY KEY, goal text NOT NULL, level text NOT NULL, minutes integer NOT NULL,
 weekdays text NOT NULL, updated timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE practice_log(
 email text NOT NULL, day date NOT NULL, PRIMARY KEY(email,day)
);
CREATE TABLE reflection(
 email text NOT NULL, day date NOT NULL, entry varchar(1500) NOT NULL,
 updated timestamptz NOT NULL DEFAULT now(), PRIMARY KEY(email,day)
);
CREATE TABLE class_review(
 reservation_id bigint PRIMARY KEY REFERENCES reservation ON DELETE CASCADE,
 stars integer NOT NULL CHECK(stars BETWEEN 1 AND 5), comments varchar(600) NOT NULL,
 updated timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE completion ADD COLUMN finished timestamptz;
ALTER TABLE completion ALTER COLUMN finished SET DEFAULT now();
CREATE INDEX finished_lesson ON completion(email,finished);
