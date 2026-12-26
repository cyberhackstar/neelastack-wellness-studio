INSERT INTO product VALUES('personal-coaching','Personal Yoga Coaching',199900);
ALTER TABLE practice ADD COLUMN prepaid boolean NOT NULL DEFAULT false;
ALTER TABLE reservation ADD COLUMN credit varchar(40) REFERENCES payment_order(order_id);
CREATE UNIQUE INDEX redeemed_credit ON reservation(credit) WHERE state <> 'cancelled';
ALTER TABLE recurring ADD COLUMN months int NOT NULL DEFAULT 1;
CREATE TABLE referral(email text PRIMARY KEY, code text UNIQUE DEFAULT replace(gen_random_uuid()::text,'-',''));
ALTER TABLE payment_order ADD COLUMN referrer text REFERENCES referral(code);
CREATE VIEW referrals AS
SELECT f.email,count(DISTINCT lower(o.email)) AS conversions
FROM referral f JOIN payment_order o ON f.code=o.referrer JOIN purchase_summary s ON s.order_id=o.order_id
WHERE s.display_status='paid' AND lower(o.email)<>f.email GROUP BY f.email;
CREATE OR REPLACE VIEW lesson_access AS
SELECT lower(email) AS email,slug FROM purchase_summary
WHERE email IS NOT NULL AND display_status IN ('paid','partial')
UNION
SELECT m.email,p.slug FROM current_members m CROSS JOIN product p
WHERE (m.plan <> 'Essential' OR p.slug='yoga-foundations') AND p.slug<>'personal-coaching'
UNION SELECT email,'yoga-foundations'::varchar(60) FROM referrals WHERE conversions>=3;

CREATE TABLE invoice (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, payment_id text UNIQUE NOT NULL,
 email text NOT NULL, issuer text NOT NULL, item text NOT NULL, amount int NOT NULL, issued timestamptz DEFAULT now()
);
CREATE FUNCTION issue_invoice() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE recipient text; description text; issuer_name text; number bigint;
BEGIN
 IF TG_TABLE_NAME='payment_order' THEN
   recipient:=lower(NEW.email);
   description:=coalesce(NEW.label,NEW.slug);
 ELSE
   SELECT email,plan||' · '||months||' month membership' INTO recipient,description FROM recurring WHERE id=NEW.contract;
 END IF;
 IF recipient IS NULL THEN RETURN NEW; END IF;
 SELECT coalesce(settings->>'fullName','AĀRA Wellness') INTO issuer_name FROM studio_profile;
 INSERT INTO invoice(payment_id,email,issuer,item,amount) VALUES(NEW.payment_id,recipient,issuer_name,description,NEW.amount)
 ON CONFLICT DO NOTHING RETURNING id INTO number;
 IF number IS NOT NULL AND TG_TABLE_NAME='renewal' THEN
   INSERT INTO studio_mail(email,subject,message) VALUES(recipient,'Membership payment receipt',
     issuer_name||' · Invoice '||number||' · '||description||' · INR '||(NEW.amount/100.0)::numeric(12,2)||' · '||NEW.payment_id);
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER order_invoice AFTER UPDATE OF status ON payment_order FOR EACH ROW
 WHEN (NEW.status='paid' AND OLD.status='pending') EXECUTE FUNCTION issue_invoice();
CREATE TRIGGER recurring_invoice AFTER INSERT ON renewal FOR EACH ROW EXECUTE FUNCTION issue_invoice();
