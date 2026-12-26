ALTER TABLE payment_order ADD COLUMN checked_at timestamptz;
ALTER TABLE payment_order ADD COLUMN check_failed boolean NOT NULL DEFAULT false;
CREATE UNIQUE INDEX payment_identity ON payment_order(payment_id) WHERE payment_id IS NOT NULL;

CREATE TABLE refund_request (
    receipt varchar(36) PRIMARY KEY,
    order_id varchar(40) NOT NULL REFERENCES payment_order(order_id),
    payment_id varchar(40) NOT NULL,
    amount int NOT NULL CHECK (amount >= 100),
    reason varchar(180) NOT NULL,
    state varchar(12) NOT NULL CHECK (state IN ('unknown','pending','processed','failed')),
    refund_id varchar(64) UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX one_open_refund ON refund_request(order_id) WHERE state IN ('unknown','pending');
CREATE INDEX refund_history ON refund_request(order_id,created_at DESC);
