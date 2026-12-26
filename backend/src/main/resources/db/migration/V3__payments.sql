-- Server-side prices in paise. The browser never decides what is charged. Demonstration values.
CREATE TABLE product (
    slug  VARCHAR(60) PRIMARY KEY,
    name  VARCHAR(80) NOT NULL,
    price INT         NOT NULL CHECK (price >= 100)
);
INSERT INTO product (slug, name, price) VALUES
    ('move-with-ease', 'Move With Ease', 149900),
    ('mindful-reset', 'The Mindful Reset', 79900),
    ('yoga-foundations', 'Yoga Foundations', 129900);

CREATE TABLE payment_order (
    order_id   VARCHAR(40) PRIMARY KEY,
    payment_id VARCHAR(40),
    slug       VARCHAR(60)  NOT NULL,
    amount     INT          NOT NULL,
    name       VARCHAR(80)  NOT NULL,
    phone      VARCHAR(20)  NOT NULL,
    email      VARCHAR(160),
    status     VARCHAR(10)  NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'paid')),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    paid_at    TIMESTAMPTZ
);
