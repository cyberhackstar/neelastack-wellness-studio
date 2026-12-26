ALTER TABLE studio_pass ADD COLUMN frozen_on date;
CREATE OR REPLACE VIEW current_members AS
SELECT m.email,m.plan,m.until_date AS expiry FROM studio_pass m
 WHERE m.frozen_on IS NULL AND m.until_date >= (now() AT TIME ZONE 'Asia/Kolkata')::date
UNION ALL
SELECT c.email,c.plan,((r.paid_until-interval '1 second') AT TIME ZONE 'Asia/Kolkata')::date
 FROM recurring c JOIN renewal r ON r.contract=c.id WHERE r.paid_until>now()
 AND r.amount > (SELECT coalesce(sum(amount),0) FROM settled_refund f WHERE f.payment_id=r.payment_id);

ALTER TABLE payment_order ADD COLUMN units smallint NOT NULL DEFAULT 1 CHECK (units IN (1,5,10,20));
ALTER TABLE reservation ADD COLUMN credit_unit smallint NOT NULL DEFAULT 1 CHECK(credit_unit BETWEEN 1 AND 20);
DROP INDEX redeemed_credit;
CREATE UNIQUE INDEX redeemed_unit ON reservation(credit,credit_unit) WHERE state<>'cancelled';
CREATE VIEW free_units AS
 SELECT o.order_id,o.paid_at,lower(o.email) AS email,n.unit
 FROM payment_order o JOIN purchase_summary s USING(order_id)
 CROSS JOIN LATERAL generate_series(1,o.units) AS n(unit)
 WHERE o.slug='personal-coaching' AND s.display_status='paid'
 AND NOT EXISTS(SELECT 1 FROM reservation r WHERE r.credit=o.order_id AND r.credit_unit=n.unit AND r.state<>'cancelled')
 AND NOT EXISTS(SELECT 1 FROM refund_request f WHERE f.order_id=o.order_id AND f.state IN ('pending','unknown'));

CREATE TABLE plan_choice(email text PRIMARY KEY,plan text NOT NULL,months int NOT NULL,amount int NOT NULL);
