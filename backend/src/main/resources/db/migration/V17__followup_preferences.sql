CREATE TABLE studio_automation(
 id int PRIMARY KEY CHECK(id=1), recovery boolean NOT NULL DEFAULT false, challenge boolean NOT NULL DEFAULT false
);
INSERT INTO studio_automation(id) VALUES(1);
ALTER TABLE registration ADD COLUMN followup_at timestamptz;
ALTER TABLE payment_order ADD COLUMN followup_at timestamptz;
CREATE TABLE followup_stop(email text PRIMARY KEY, stopped_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE followup_attempt(
 kind text NOT NULL, source_id text NOT NULL, attempted timestamptz NOT NULL DEFAULT now(),
 state text NOT NULL DEFAULT 'uncertain', PRIMARY KEY(kind,source_id)
);
CREATE INDEX order_due ON payment_order(followup_at) WHERE followup_at IS NOT NULL;
CREATE INDEX challenge_due ON registration(followup_at) WHERE followup_at IS NOT NULL;
CREATE VIEW due_followups AS
 SELECT 'recovery'::text AS kind,p.order_id::text AS source_id,lower(p.email) AS email,p.followup_at AS due
 FROM payment_order p,studio_automation a WHERE a.recovery AND p.status='pending'
 AND p.followup_at BETWEEN now()-interval '36 hours' AND now()
 AND NOT EXISTS(SELECT 1 FROM payment_order x WHERE lower(x.email)=lower(p.email) AND x.slug=p.slug
    AND (x.created_at>p.created_at OR x.status='paid'))
 UNION ALL
 SELECT 'challenge',r.id::text,lower(r.email),r.followup_at
 FROM registration r,studio_automation a WHERE a.challenge AND r.kind='challenge'
 AND r.followup_at BETWEEN now()-interval '48 hours' AND now()
 AND NOT EXISTS(SELECT 1 FROM payment_order x WHERE lower(x.email)=lower(r.email) AND x.status='paid')
 AND NOT EXISTS(SELECT 1 FROM current_members x WHERE x.email=lower(r.email))
 AND NOT EXISTS(SELECT 1 FROM recurring x WHERE x.email=lower(r.email) AND x.state NOT IN ('expired','cancelled','completed'));
CREATE VIEW eligible_followups AS
 SELECT d.* FROM due_followups d
 WHERE d.email IS NOT NULL AND NOT EXISTS(SELECT 1 FROM followup_stop s WHERE s.email=d.email)
 AND NOT EXISTS(SELECT 1 FROM followup_attempt f WHERE f.kind=d.kind AND f.source_id=d.source_id);
