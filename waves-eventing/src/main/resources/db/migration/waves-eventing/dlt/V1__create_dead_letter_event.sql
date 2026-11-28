CREATE TABLE dead_letter_event (
    id                 BIGSERIAL    PRIMARY KEY,
    original_topic     VARCHAR(128) NOT NULL,
    original_partition INT          NOT NULL,
    original_offset    BIGINT       NOT NULL,
    dlt_topic          VARCHAR(128) NOT NULL,
    consumer_group     VARCHAR(128) NOT NULL,
    event_id           VARCHAR(64),
    event_key          VARCHAR(128),
    event_type         VARCHAR(256),
    payload_json       TEXT         NOT NULL,
    traceparent        VARCHAR(128),
    exception_class    VARCHAR(256),
    exception_message  TEXT,
    stacktrace         TEXT,
    status             VARCHAR(16)  NOT NULL DEFAULT 'OPEN',
    replay_count       INT          NOT NULL DEFAULT 0,
    replayed_at        TIMESTAMP,
    resolution_note    TEXT,
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_dlt_origin UNIQUE (original_topic, original_partition, original_offset, consumer_group)
);

CREATE INDEX idx_dlt_status_topic ON dead_letter_event (status, original_topic, created_at DESC);
