CREATE OR REPLACE VIEW lesson_access AS
SELECT lower(email) AS email,slug FROM purchase_summary
WHERE email IS NOT NULL AND display_status IN ('paid','partial')
UNION
SELECT m.email,p.slug FROM current_members m CROSS JOIN product p
WHERE (m.plan <> 'Essential' OR p.slug='yoga-foundations') AND p.slug<>'personal-coaching'
UNION SELECT email,'yoga-foundations'::varchar(60) FROM referrals WHERE conversions>=3
 AND EXISTS(SELECT 1 FROM studio_profile WHERE settings->>'rewards'='yes');
