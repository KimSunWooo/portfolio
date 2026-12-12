CREATE TABLE ax_intake_quota (
    owner_id BIGINT PRIMARY KEY
) ENGINE=InnoDB;

CREATE TABLE ax_intake (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    policy_epoch INT NOT NULL,
    policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_scope TINYINT NOT NULL,
    state ENUM('CLARIFY','CONFIRMABLE','CONFIRMED','REJECTED','EXPIRED') NOT NULL,
    anchor_day DATE NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    clarification_count TINYINT NOT NULL DEFAULT 0,
    from_day DATE,
    to_day DATE,
    source ENUM('LIVE','DEMO'),
    candidate_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    confirmed_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    error_code VARCHAR(40),
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    purge_at DATETIME(6),
    goal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    UNIQUE KEY uq_ax_intake_goal (goal_id),
    INDEX idx_ax_intake_quota (owner_id, created_at),
    INDEX idx_ax_intake_purge (purge_at, id),
    INDEX idx_ax_intake_expire (expires_at, id),
    FOREIGN KEY (goal_id) REFERENCES ax_goal(id),
    CHECK (source_scope BETWEEN 1 AND 3),
    CHECK (clarification_count BETWEEN 0 AND 3),
    CHECK ((state = 'CONFIRMED') = (goal_id IS NOT NULL)),
    CHECK ((goal_id IS NULL) = (confirmed_hash IS NULL)),
    CHECK (expires_at > created_at)
) ENGINE=InnoDB;

CREATE TABLE ax_intake_receipt (
    actor_id BIGINT NOT NULL,
    route ENUM('CREATE','CLARIFY','CONFIRM') NOT NULL,
    resource_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    key_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    intake_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    response_json JSON,
    replay_until DATETIME(6),
    result_code VARCHAR(40),
    expires_at DATETIME(6) NOT NULL,
    PRIMARY KEY (actor_id, route, resource_key, key_hash),
    INDEX idx_ax_intake_receipt_expire (expires_at),
    INDEX idx_ax_intake_receipt_replay (replay_until),
    FOREIGN KEY (intake_id) REFERENCES ax_intake(id)
) ENGINE=InnoDB;
