CREATE TABLE recurring (
    id varchar(64) PRIMARY KEY, email varchar(160) NOT NULL, plan text NOT NULL, provider_plan text NOT NULL,
    amount int NOT NULL, checkout text NOT NULL, state text NOT NULL DEFAULT 'created',
    ending boolean NOT NULL DEFAULT false, event_time bigint DEFAULT 0, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX current_contract ON recurring(email) WHERE state NOT IN ('completed','cancelled','expired');
CREATE TABLE renewal (
    payment_id varchar(40) PRIMARY KEY, contract varchar(64) NOT NULL REFERENCES recurring,
    paid_until timestamptz NOT NULL, amount int NOT NULL, recorded timestamptz DEFAULT now()
);
CREATE VIEW current_members AS
SELECT m.email,m.plan,m.until_date AS expiry FROM studio_pass m
 WHERE m.until_date >= (now() AT TIME ZONE 'Asia/Kolkata')::date
UNION ALL
SELECT c.email,c.plan,((r.paid_until-interval '1 second') AT TIME ZONE 'Asia/Kolkata')::date
 FROM recurring c JOIN renewal r ON r.contract=c.id WHERE r.paid_until>now()
 AND r.amount > (SELECT coalesce(sum(amount),0) FROM settled_refund f WHERE f.payment_id=r.payment_id);
CREATE OR REPLACE VIEW lesson_access AS
SELECT lower(email) AS email,slug FROM purchase_summary
WHERE email IS NOT NULL AND display_status IN ('paid','partial')
UNION
SELECT m.email,p.slug FROM current_members m CROSS JOIN product p
WHERE m.plan <> 'Essential' OR p.slug='yoga-foundations';
