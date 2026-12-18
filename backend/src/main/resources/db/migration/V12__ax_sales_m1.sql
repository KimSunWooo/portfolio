CREATE TABLE ax_goal (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    policy_epoch INT NOT NULL,
    template VARCHAR(32) NOT NULL,
    from_day DATE NOT NULL,
    to_day DATE NOT NULL,
    source ENUM('LIVE','DEMO') NOT NULL,
    control ENUM('RUN','PAUSING','PAUSED','CANCELLING','CANCELLED') NOT NULL DEFAULT 'RUN',
    version BIGINT NOT NULL DEFAULT 1,
    audit_seq BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    deadline_at DATETIME(6) NOT NULL,
    INDEX idx_ax_goal_owner (owner_id, created_at, id),
    CHECK (DATEDIFF(to_day, from_day) BETWEEN 0 AND 30),
    CHECK (deadline_at > created_at)
) ENGINE=InnoDB;

CREATE TABLE ax_task (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    goal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status ENUM('READY','RUNNING','BACKOFF','SUCCEEDED','FAILED','CANCELLED','EXPIRED') NOT NULL,
    attempt_count TINYINT NOT NULL DEFAULT 0,
    fence BIGINT NOT NULL DEFAULT 0,
    worker_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    lease_until DATETIME(6),
    next_run_at DATETIME(6),
    expires_at DATETIME(6),
    error_code VARCHAR(40),
    UNIQUE KEY uq_ax_task_root (goal_id),
    INDEX idx_ax_task_queue (status, next_run_at, id),
    INDEX idx_ax_task_lease (status, lease_until, id),
    INDEX idx_ax_task_deadline (expires_at, id),
    FOREIGN KEY (goal_id) REFERENCES ax_goal(id),
    CHECK (attempt_count BETWEEN 0 AND 3)
) ENGINE=InnoDB;

CREATE TABLE ax_attempt (
    task_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    attempt_no TINYINT NOT NULL,
    fence BIGINT NOT NULL,
    status ENUM('RUNNING','SUCCEEDED','FAILED','ABANDONED') NOT NULL,
    started_at DATETIME(6) NOT NULL,
    ended_at DATETIME(6),
    error_code VARCHAR(40),
    PRIMARY KEY (task_id, attempt_no),
    UNIQUE KEY uq_ax_attempt_fence (task_id, fence),
    FOREIGN KEY (task_id) REFERENCES ax_task(id)
) ENGINE=InnoDB;

CREATE TABLE ax_invocation (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    task_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    attempt_no TINYINT NOT NULL,
    kind ENUM('SALES_SUMMARY','REPORT_RENDER') NOT NULL,
    tool_version VARCHAR(40) NOT NULL,
    status ENUM('RUNNING','SUCCEEDED','FAILED','ABANDONED') NOT NULL,
    read_session_id BIGINT,
    args_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    started_at DATETIME(6) NOT NULL,
    ended_at DATETIME(6),
    UNIQUE KEY uq_ax_invocation_attempt (task_id, attempt_no, kind),
    UNIQUE KEY uq_ax_invocation_task (task_id, id),
    FOREIGN KEY (task_id, attempt_no) REFERENCES ax_attempt(task_id, attempt_no)
) ENGINE=InnoDB;

CREATE TABLE ax_artifact (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    task_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    invocation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    type ENUM('SALES_SNAPSHOT','SALES_REPORT') NOT NULL,
    schema_version INT NOT NULL,
    sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload TEXT CHARACTER SET utf8mb4 NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_ax_artifact_type (task_id, type),
    UNIQUE KEY uq_ax_artifact_task (task_id, id),
    UNIQUE KEY uq_ax_artifact_invocation (invocation_id),
    FOREIGN KEY (task_id, invocation_id) REFERENCES ax_invocation(task_id, id),
    CHECK (JSON_VALID(payload))
) ENGINE=InnoDB;

CREATE TABLE ax_checkpoint (
    task_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    phase ENUM('SNAPSHOT_SAVED','REPORT_VERIFIED') NOT NULL,
    artifact_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fence BIGINT NOT NULL,
    sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (task_id, phase),
    FOREIGN KEY (task_id, artifact_id) REFERENCES ax_artifact(task_id, id),
    FOREIGN KEY (task_id, fence) REFERENCES ax_attempt(task_id, fence)
) ENGINE=InnoDB;

CREATE TABLE ax_audit (
    goal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    seq BIGINT NOT NULL,
    actor_id BIGINT,
    event_type VARCHAR(32) NOT NULL,
    from_status VARCHAR(20),
    to_status VARCHAR(20) NOT NULL,
    reason VARCHAR(40),
    target_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (goal_id, seq),
    FOREIGN KEY (goal_id) REFERENCES ax_goal(id)
) ENGINE=InnoDB;

CREATE TABLE ax_command (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    actor_id BIGINT NOT NULL,
    route ENUM('CREATE','CONTROL') NOT NULL,
    resource_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    idempotency_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    goal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    response_json TEXT CHARACTER SET utf8mb4,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_ax_command (actor_id, route, resource_key, idempotency_key),
    FOREIGN KEY (goal_id) REFERENCES ax_goal(id),
    CHECK (response_json IS NULL OR JSON_VALID(response_json))
) ENGINE=InnoDB;

CREATE TABLE ax_worker_slot (
    id TINYINT PRIMARY KEY,
    task_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    fence BIGINT,
    UNIQUE KEY uq_ax_slot_task (task_id),
    INDEX idx_ax_slot_free (task_id, id),
    FOREIGN KEY (task_id, fence) REFERENCES ax_attempt(task_id, fence),
    CHECK (id BETWEEN 1 AND 2),
    CHECK ((task_id IS NULL) = (fence IS NULL))
) ENGINE=InnoDB;

INSERT INTO ax_worker_slot (id) VALUES (1), (2);
