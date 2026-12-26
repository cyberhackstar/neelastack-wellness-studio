CREATE TABLE studio_pass (
    email varchar(160) PRIMARY KEY,
    plan varchar(20) NOT NULL CHECK (plan IN ('Essential','Signature','Private')),
    until_date date NOT NULL,
    reminded boolean NOT NULL DEFAULT false
);
CREATE VIEW lesson_access AS
SELECT lower(email) AS email,slug FROM purchase_summary
WHERE email IS NOT NULL AND display_status IN ('paid','partial')
UNION
SELECT m.email,p.slug FROM studio_pass m CROSS JOIN product p
WHERE m.until_date >= (now() AT TIME ZONE 'Asia/Kolkata')::date
AND (m.plan <> 'Essential' OR p.slug='yoga-foundations');
