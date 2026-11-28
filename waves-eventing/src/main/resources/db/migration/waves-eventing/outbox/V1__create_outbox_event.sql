CREATE TABLE outbox_event (
    id              BIGSERIAL    PRIMARY KEY,
    event_id        VARCHAR(64)  NOT NULL UNIQUE,
    topic           VARCHAR(128) NOT NULL,
    event_key       VARCHAR(128) NOT NULL,
    event_type      VARCHAR(256) NOT NULL,
    payload_json    TEXT         NOT NULL,
    traceparent     VARCHAR(128),
    status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    retry_count     INT          NOT NULL DEFAULT 0,
    next_retry_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error      TEXT,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at         TIMESTAMP
);

CREATE INDEX idx_outbox_pending_poll ON outbox_event (status, next_retry_at, id);
CREATE INDEX idx_outbox_sent_cleanup ON outbox_event (status, sent_at);
