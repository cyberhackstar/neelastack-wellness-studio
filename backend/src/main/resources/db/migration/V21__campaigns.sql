ALTER TABLE registration ADD COLUMN source text, ADD COLUMN campaign text;
CREATE INDEX registration_campaign ON registration(created_at,source,campaign);
ALTER TABLE studio_automation ADD COLUMN interest boolean NOT NULL DEFAULT false,
 ADD COLUMN reward_target integer NOT NULL DEFAULT 3 CHECK(reward_target BETWEEN 1 AND 20);
CREATE TABLE promotion (
 tag text PRIMARY KEY, headline text NOT NULL, caption text NOT NULL, destination text NOT NULL,
 coupon text REFERENCES studio_offer(code) ON DELETE CASCADE, starts date NOT NULL,
 ends date NOT NULL CHECK(ends>=starts), published boolean NOT NULL DEFAULT false
);
CREATE VIEW live_promotion AS
 SELECT p.*,o.percent FROM promotion p LEFT JOIN studio_offer o ON o.code=p.coupon
 WHERE published AND (now() AT TIME ZONE 'Asia/Kolkata')::date BETWEEN p.starts AND p.ends
 AND (p.coupon IS NULL OR (now() AT TIME ZONE 'Asia/Kolkata')::date
 BETWEEN coalesce(o.starts,p.starts) AND o.ends);

CREATE OR REPLACE VIEW lesson_access AS
SELECT lower(email) AS email,slug FROM purchase_summary
WHERE email IS NOT NULL AND display_status IN ('paid','partial')
UNION
SELECT m.email,p.slug FROM current_members m CROSS JOIN product p
WHERE (m.plan <> 'Essential' OR p.slug='yoga-foundations') AND p.slug<>'personal-coaching'
UNION SELECT email,'yoga-foundations'::varchar(60) FROM referrals
 WHERE conversions>=(SELECT reward_target FROM studio_automation)
 AND EXISTS(SELECT 1 FROM studio_profile WHERE settings->>'rewards'='yes');

ALTER VIEW due_followups RENAME TO original_due;
CREATE VIEW due_followups AS SELECT * FROM original_due
 UNION ALL
 SELECT 'interest',r.id::text,lower(r.email),r.followup_at
 FROM registration r CROSS JOIN studio_automation a
 WHERE a.interest AND r.kind='interest' AND r.followup_at BETWEEN now()-interval '24 hours' AND now()
 AND NOT EXISTS(SELECT FROM lead_action l WHERE l.registration_id=r.id AND l.stage<>'New')
 AND NOT EXISTS(SELECT FROM registration newer WHERE lower(newer.email)=lower(r.email) AND newer.id>r.id)
 AND NOT EXISTS(SELECT FROM current_members m WHERE m.email=lower(r.email))
 AND NOT EXISTS(SELECT FROM payment_order o WHERE lower(o.email)=lower(r.email) AND o.status='paid');
CREATE OR REPLACE VIEW eligible_followups AS
 SELECT d.* FROM due_followups d
 WHERE d.email IS NOT NULL AND NOT EXISTS(SELECT 1 FROM followup_stop s WHERE s.email=d.email)
 AND NOT EXISTS(SELECT 1 FROM followup_attempt f WHERE f.kind=d.kind AND f.source_id=d.source_id);
