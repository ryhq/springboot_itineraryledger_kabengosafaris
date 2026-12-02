-- An availability request is no longer always about a lodge.
--
-- A seat on a scheduled sector is asked for the same way a room is - write to the supplier, wait,
-- chase, record the answer - and until now a flight could only be priced and billed, never asked
-- about. Air Excel's seats were held by somebody remembering to ring them, which is a record that
-- lives in one person's head.
--
-- The subject is therefore named rather than assumed. accommodation_id becomes nullable and
-- airline_id joins it; exactly one of the two is set, which the service enforces and the DTO
-- reports.

ALTER TABLE availability_requests
  ADD COLUMN subject_type VARCHAR(20) NOT NULL DEFAULT 'ACCOMMODATION',
  MODIFY COLUMN accommodation_id BIGINT NULL,
  ADD COLUMN airline_id BIGINT NULL,
  ADD CONSTRAINT fk_availability_request_airline
      FOREIGN KEY (airline_id) REFERENCES airlines (id);

CREATE INDEX idx_availability_request_airline ON availability_requests (airline_id);

-- The coverage join gains the other kind of subject. A row holds one or the other, never both:
-- a request covers nights or it covers sectors.
--
-- ON DELETE SET NULL rather than cascade, for the same reason the stay side is nulled: the ask
-- still happened, and a carrier written to about a sector since removed from the trip is exactly
-- what somebody needs to see before writing again.
ALTER TABLE availability_request_stays
  ADD COLUMN safari_day_flight_id BIGINT NULL,
  ADD CONSTRAINT fk_ar_stay_flight
      FOREIGN KEY (safari_day_flight_id) REFERENCES safari_day_flights (id) ON DELETE SET NULL;

CREATE INDEX idx_ar_stay_flight ON availability_request_stays (safari_day_flight_id);

-- Its own uniqueness, beside the nights'. MySQL lets NULLs repeat in a unique index, so the
-- existing uq_availability_request_stay does not object to a request made of flights, and this
-- one does not object to a request made of nights.
ALTER TABLE availability_request_stays
  ADD CONSTRAINT uq_availability_request_flight
      UNIQUE (availability_request_id, safari_day_flight_id);
