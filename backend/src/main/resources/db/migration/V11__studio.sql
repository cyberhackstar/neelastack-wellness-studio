CREATE TABLE studio_profile (
 id integer PRIMARY KEY CHECK(id=1), revision integer NOT NULL DEFAULT 0,
 settings jsonb NOT NULL DEFAULT '{}'
);
INSERT INTO studio_profile(id) VALUES (1);
CREATE TABLE studio_history (revision integer PRIMARY KEY, settings jsonb NOT NULL, published timestamptz DEFAULT now());
CREATE TABLE studio_staff (username text PRIMARY KEY, password_hash text NOT NULL, role text NOT NULL CHECK(role IN ('SCHEDULE','SALES')), email text NOT NULL);
CREATE TABLE studio_offer (code text PRIMARY KEY, percent int NOT NULL CHECK(percent BETWEEN 1 AND 80), ends date NOT NULL);
CREATE TABLE visit (day date DEFAULT current_date, source text, campaign text, hits bigint DEFAULT 1, PRIMARY KEY(day,source,campaign));
ALTER TABLE payment_order ADD COLUMN campaign text, ADD COLUMN source text, ADD COLUMN coupon text, ADD COLUMN label text;
