-- waves-auth 初始 schema：用户、角色、权限及关联表。
-- 字段定义与 waves-auth/.../entity/*.kt 的 JPA 注解一一对应。
-- 任何字段演进都通过追加 V<next>__xxx.sql 实现，禁止修改本文件。

CREATE TABLE sys_user (
    id            BIGSERIAL    PRIMARY KEY,
    user_code     VARCHAR(64)  NOT NULL,
    username      VARCHAR(64)  NOT NULL,
    display_name  VARCHAR(128) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status        VARCHAR(32)  NOT NULL,
    last_login_at TIMESTAMP,
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at    TIMESTAMP    NOT NULL,
    updated_at    TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX uk_sys_user_code     ON sys_user (user_code);
CREATE UNIQUE INDEX uk_sys_user_username ON sys_user (username);

CREATE TABLE sys_role (
    id          BIGSERIAL    PRIMARY KEY,
    role_code   VARCHAR(64)  NOT NULL,
    role_name   VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    built_in    BOOLEAN      NOT NULL DEFAULT FALSE,
    status      VARCHAR(32)  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL,
    updated_at  TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX uk_sys_role_code ON sys_role (role_code);

CREATE TABLE sys_permission (
    id               BIGSERIAL    PRIMARY KEY,
    perm_code        VARCHAR(128) NOT NULL,
    display_name     VARCHAR(128) NOT NULL,
    domain           VARCHAR(64)  NOT NULL,
    perm_group       VARCHAR(64)  NOT NULL,
    source_service   VARCHAR(64)  NOT NULL,
    status           VARCHAR(32)  NOT NULL,
    last_reported_at TIMESTAMP    NOT NULL,
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       TIMESTAMP    NOT NULL,
    updated_at       TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX uk_sys_perm_code    ON sys_permission (perm_code);
CREATE INDEX        idx_sys_perm_domain ON sys_permission (domain);

CREATE TABLE sys_user_role (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT    NOT NULL REFERENCES sys_user (id) ON DELETE CASCADE,
    role_id    BIGINT    NOT NULL REFERENCES sys_role (id) ON DELETE CASCADE,
    created_at TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_sys_user_role ON sys_user_role (user_id, role_id);

CREATE TABLE sys_role_permission (
    id            BIGSERIAL PRIMARY KEY,
    role_id       BIGINT    NOT NULL REFERENCES sys_role (id) ON DELETE CASCADE,
    permission_id BIGINT    NOT NULL REFERENCES sys_permission (id) ON DELETE CASCADE,
    created_at    TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_sys_role_perm ON sys_role_permission (role_id, permission_id);
