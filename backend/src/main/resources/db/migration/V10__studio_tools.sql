CREATE TABLE reminder_choice (
  email varchar(160) PRIMARY KEY, phone varchar(16) NOT NULL,
  requested timestamptz NOT NULL DEFAULT now(), approved timestamptz
);
CREATE TABLE reminder_log (
  booking bigint PRIMARY KEY REFERENCES reservation ON DELETE CASCADE,
  attempted timestamptz DEFAULT now(), state text NOT NULL DEFAULT 'unknown'
);
CREATE TABLE editorial (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  kind text NOT NULL CHECK(kind IN ('notice','faq','testimonial','link')),
  heading varchar(120) NOT NULL, body varchar(600) NOT NULL, position int NOT NULL, published boolean NOT NULL
);
