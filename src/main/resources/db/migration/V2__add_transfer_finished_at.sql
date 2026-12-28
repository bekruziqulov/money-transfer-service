-- When the vendor decision was applied
ALTER TABLE transfers ADD COLUMN finished_at TIMESTAMPTZ;

-- The real time of earlier transfers was not saved
UPDATE transfers SET finished_at = created_at WHERE status <> 'PENDING';

ALTER TABLE transfers ADD CONSTRAINT ck_transfers_finished_at_only_when_finished
    CHECK ((status = 'PENDING') = (finished_at IS NULL));
