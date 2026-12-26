CREATE TABLE studio_asset(
 file_name text PRIMARY KEY, label varchar(120) NOT NULL,
 kind text NOT NULL CHECK(kind IN ('image','lesson')), bytes bigint NOT NULL CHECK(bytes>0),
 created timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE lesson_state(
 email text NOT NULL, lesson_id bigint REFERENCES lesson ON DELETE CASCADE,
 favourite boolean DEFAULT false NOT NULL,
 position_seconds integer DEFAULT 0 NOT NULL CHECK(position_seconds>=0),
 updated timestamptz DEFAULT now(), PRIMARY KEY(email,lesson_id)
);
