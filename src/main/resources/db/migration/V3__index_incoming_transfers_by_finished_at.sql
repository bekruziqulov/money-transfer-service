-- History dates incoming transfers by when the money arrived
CREATE INDEX ix_transfers_receiver_finished_at ON transfers (receiver_id, finished_at) WHERE status = 'COMPLETED';

DROP INDEX ix_transfers_receiver_created_at;
