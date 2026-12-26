CREATE TABLE push_device(
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 email text NOT NULL, endpoint text UNIQUE NOT NULL, created timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX push_owner ON push_device(email);
CREATE TABLE push_delivery(
 device bigint REFERENCES push_device ON DELETE CASCADE,
 reservation_id bigint REFERENCES reservation ON DELETE CASCADE,
 starts timestamptz NOT NULL, PRIMARY KEY(device,reservation_id,starts)
);
