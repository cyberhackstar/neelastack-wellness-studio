-- Keep signed events independent of order arrival so late captures cannot restore refunded access.
CREATE TABLE settled_refund (
    refund_id varchar(64) PRIMARY KEY, payment_id varchar(40) NOT NULL,
    amount int NOT NULL CHECK (amount > 0), received_at timestamptz DEFAULT now()
);
CREATE INDEX refund_payment ON settled_refund(payment_id);
CREATE VIEW purchase_summary AS
SELECT o.*, coalesce(r.total,0) AS refunded,
  CASE WHEN o.status='paid' AND r.total>=o.amount THEN 'refunded'
       WHEN o.status='paid' AND r.total>0 THEN 'partial'
       ELSE o.status END AS display_status
FROM payment_order o LEFT JOIN (
    SELECT payment_id,sum(amount) AS total FROM settled_refund GROUP BY payment_id
) r ON r.payment_id=o.payment_id;
