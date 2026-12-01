-- Who we pay for a seat.
--
-- An airline is a service in the catalogue; a vendor is an account we settle. They are usually
-- the same organisation, and not always: a consolidator invoices for several carriers. Same
-- shape as accommodations.vendor_id and parks' authority, and optional for the same reason -
-- a carrier nobody has billed yet should not block a flight being added to a day.
--
-- Without it a flight on a safari day could be sold to the client and never billed by the
-- supplier: the money went out through a bill that pointed at nothing on the trip.
ALTER TABLE airlines
  ADD COLUMN vendor_id BIGINT NULL,
  ADD CONSTRAINT fk_airlines_vendor FOREIGN KEY (vendor_id) REFERENCES vendors (id);

-- And a seat becomes a thing a bill can pay for.
--
-- subject_type is a MySQL enum column, not a varchar, so the four values it was created with
-- are the only four it will take: writing FLIGHT would be rejected at COMMIT, as a truncation
-- error naming neither the column nor the value. EnumColumnsAcceptTheirValuesTest caught this
-- before it shipped, which is the entire reason that test exists.
--
-- A flight has been priced into every estimate that carries one and billed by nobody: the
-- carrier's invoice went on a bill pointing at the trip and at nothing on it.
ALTER TABLE expense_allocations
  MODIFY COLUMN subject_type
    ENUM ('ACCOMMODATION','DAY_ACTIVITY','PARK','PARK_ACTIVITY','FLIGHT') NOT NULL;
