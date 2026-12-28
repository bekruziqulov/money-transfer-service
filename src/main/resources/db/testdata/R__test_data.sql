-- Test data only, never load it in production.
-- Every test user has the password "password123".
INSERT INTO users (username, password_hash, balance)
VALUES ('ali', '$2a$10$uH9LDADSv5OkspbJcwiz0eD7XohzUCLjQaPq.PpOyfo2JaxRxAO/a', 1000000.00),
       ('vali', '$2a$10$Xi1BsyD7PgSpcXwA6IznU.gTYnh7BC11q/AHRCh7NIUsukinTXjIi', 500000.00),
       ('gani', '$2a$10$wXkb8AEv2Pe10c.vO./pJe2t4Z1ixOS2ojqd9J76dsdRLnHB4gS3q', 50000.00)
ON CONFLICT DO NOTHING;

INSERT INTO transfers (reference, sender_id, receiver_id, amount, status, created_at, idempotency_key, next_attempt_at,
                       finished_at)
SELECT t.reference::uuid, s.id, r.id, t.amount, t.status, t.created_at::timestamptz, t.idempotency_key,
       t.created_at::timestamptz, t.created_at::timestamptz + interval '1 second'
FROM (VALUES
    ('0b0f6a52-6c0e-4c0e-9d7e-3f1f5a1c0001', 'ali', 'vali', 150000.00, 'COMPLETED', '2026-12-01T09:00:00Z', 'test-1'),
    ('0b0f6a52-6c0e-4c0e-9d7e-3f1f5a1c0002', 'vali', 'ali', 25000.50, 'COMPLETED', '2026-12-05T14:30:00Z', 'test-1'),
    ('0b0f6a52-6c0e-4c0e-9d7e-3f1f5a1c0003', 'ali', 'gani', 70000.00, 'REJECTED', '2026-12-10T11:15:00Z', 'test-2'),
    ('0b0f6a52-6c0e-4c0e-9d7e-3f1f5a1c0004', 'gani', 'ali', 10000.00, 'COMPLETED', '2026-12-15T18:45:00Z', 'test-1')
) AS t (reference, sender, receiver, amount, status, created_at, idempotency_key)
JOIN users s ON s.username = t.sender
JOIN users r ON r.username = t.receiver
ON CONFLICT DO NOTHING;
