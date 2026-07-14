-- waves-task 初始 schema：任务聚合根。
-- 字段定义与 waves-task/.../entity/Task.kt 的 JPA 注解一一对应。
-- 任何字段演进都通过追加 V<next>__xxx.sql 实现，禁止修改本文件。

-- ========== task ==========
CREATE TABLE task (
    id              BIGSERIAL       PRIMARY KEY,
    task_code       VARCHAR(64)     NOT NULL,
    type            VARCHAR(64)     NOT NULL,
    category        VARCHAR(32)     NOT NULL,
    status          VARCHAR(32)     NOT NULL,
    input_file_url  VARCHAR(512),
    output_file_url VARCHAR(512),
    params_json     VARCHAR(4000)   NOT NULL,
    total_rows      INTEGER         NOT NULL,
    processed_rows  INTEGER         NOT NULL,
    failed_rows     INTEGER         NOT NULL,
    started_at      TIMESTAMP,
    finished_at     TIMESTAMP,
    error_message   VARCHAR(1024),
    cancelled_by    VARCHAR(64),
    created_at      TIMESTAMP       NOT NULL,
    updated_at      TIMESTAMP       NOT NULL
);
CREATE UNIQUE INDEX idx_task_code     ON task (task_code);
CREATE INDEX        idx_task_status   ON task (status);
CREATE INDEX        idx_task_category ON task (category);
