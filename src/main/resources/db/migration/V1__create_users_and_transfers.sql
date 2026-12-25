CREATE TABLE users (
    id            BIGINT GENERATED ALWAYS AS IDENTITY,
    username      VARCHAR(50)    NOT NULL,
    password_hash VARCHAR(100)   NOT NULL,
    balance       NUMERIC(19, 2) NOT NULL DEFAULT 0,

    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uq_users_username UNIQUE (username),
    CONSTRAINT ck_users_balance_not_negative CHECK (balance >= 0)
);

CREATE TABLE transfers (
    reference       UUID           NOT NULL,
    sender_id       BIGINT         NOT NULL,
    receiver_id     BIGINT         NOT NULL,
    amount          NUMERIC(19, 2) NOT NULL,
    status          VARCHAR(20)    NOT NULL,
    created_at      TIMESTAMPTZ    NOT NULL,
    idempotency_key VARCHAR(64)    NOT NULL,
    next_attempt_at TIMESTAMPTZ    NOT NULL,
    attempts        INT            NOT NULL DEFAULT 0,

    CONSTRAINT pk_transfers PRIMARY KEY (reference),
    CONSTRAINT fk_transfers_sender FOREIGN KEY (sender_id) REFERENCES users (id),
    CONSTRAINT fk_transfers_receiver FOREIGN KEY (receiver_id) REFERENCES users (id),
    CONSTRAINT uq_transfers_sender_idempotency_key UNIQUE (sender_id, idempotency_key),
    CONSTRAINT ck_transfers_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_transfers_status CHECK (status IN ('PENDING', 'COMPLETED', 'REJECTED')),
    CONSTRAINT ck_transfers_not_to_self CHECK (sender_id <> receiver_id)
);

-- History looks up a user both as sender and as receiver
CREATE INDEX ix_transfers_sender_created_at ON transfers (sender_id, created_at);
CREATE INDEX ix_transfers_receiver_created_at ON transfers (receiver_id, created_at);

-- The retry job reads only PENDING rows
CREATE INDEX ix_transfers_pending_next_attempt ON transfers (next_attempt_at) WHERE status = 'PENDING';
