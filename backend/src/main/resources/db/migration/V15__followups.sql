CREATE TABLE lead_action(
 registration_id bigint REFERENCES registration(id) ON DELETE CASCADE PRIMARY KEY,
 stage text NOT NULL CHECK(stage IN ('New','Contacted','Trial booked','Joined','Closed')),
 follow_up date, note varchar(800) NOT NULL, actor text NOT NULL,
 revision integer NOT NULL, updated timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX lead_due ON lead_action(follow_up);
CREATE TABLE studio_activity(
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 actor text NOT NULL, operation text NOT NULL, resource text NOT NULL, created timestamptz DEFAULT now()
);
