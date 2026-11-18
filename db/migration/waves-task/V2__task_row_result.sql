-- 导入任务行级明细：一行数据在预检查与执行阶段的实时状态（前端轮询展示）。
-- 字段定义与 waves-task/.../entity/TaskRowResult.kt 的 JPA 注解一一对应。
-- 不做指向 task 表的外键（与 V1 风格一致），删除任务时由服务层级联清理。

CREATE TABLE task_row_result (
    id            BIGSERIAL    PRIMARY KEY,
    task_id       BIGINT       NOT NULL,
    row_index     INTEGER      NOT NULL,
    row_key       VARCHAR(255),
    status        VARCHAR(32)  NOT NULL,
    stage         VARCHAR(32),
    error_message VARCHAR(1024),
    payload       TEXT,
    created_at    TIMESTAMP    NOT NULL,
    updated_at    TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX uk_trr_task_row  ON task_row_result (task_id, row_index);
CREATE INDEX        idx_trr_task_id  ON task_row_result (task_id);
