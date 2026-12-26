CREATE TABLE login_code (
    email varchar(160) PRIMARY KEY, digest text NOT NULL, attempts int NOT NULL DEFAULT 0,
    issued timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE student_session (
    digest text PRIMARY KEY, email varchar(160) NOT NULL, expires timestamptz NOT NULL
);
CREATE INDEX student_expiry ON student_session(expires);
CREATE TABLE practice (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title varchar(80) NOT NULL, starts timestamptz NOT NULL UNIQUE,
    minutes int NOT NULL CHECK (minutes BETWEEN 10 AND 240),
    capacity int NOT NULL CHECK (capacity BETWEEN 1 AND 500),
    meeting text NOT NULL, cancelled boolean NOT NULL DEFAULT false
);
CREATE TABLE reservation (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    practice_id bigint NOT NULL REFERENCES practice,
    email varchar(160) NOT NULL,
    state text NOT NULL CHECK (state IN ('booked','waiting','attended','cancelled')),
    reminded boolean NOT NULL DEFAULT false
);
CREATE UNIQUE INDEX one_seat ON reservation(practice_id,email) WHERE state <> 'cancelled';
CREATE INDEX student_history ON reservation(email);
CREATE TABLE studio_mail (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, email text NOT NULL,
    subject text NOT NULL, message text NOT NULL, attempts int NOT NULL DEFAULT 0,
    retry_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE studio_copy (
    id int PRIMARY KEY CHECK(id=1), intro varchar(280) NOT NULL, bio varchar(900) NOT NULL,
    instagram varchar(200) NOT NULL, youtube varchar(200) NOT NULL, whatsapp varchar(16) NOT NULL
);
CREATE TABLE lesson (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, slug varchar(60) REFERENCES product NOT NULL,
    title varchar(100) NOT NULL, url text NOT NULL
);
CREATE TABLE completion (
    lesson_id bigint REFERENCES lesson ON DELETE CASCADE, email varchar(160), PRIMARY KEY(lesson_id,email)
);
