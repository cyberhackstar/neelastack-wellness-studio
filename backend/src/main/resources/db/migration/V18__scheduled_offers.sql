ALTER TABLE studio_offer ADD COLUMN starts date;
ALTER TABLE studio_offer ADD CONSTRAINT offer_window CHECK(starts IS NULL OR starts<=ends);
