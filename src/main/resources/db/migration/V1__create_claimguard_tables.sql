CREATE TABLE cg_claim (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    claim_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    employee_id VARCHAR(64) NOT NULL,
    department VARCHAR(128) NOT NULL,
    submitted_date DATE NOT NULL,
    notes TEXT NOT NULL,
    status VARCHAR(32) NOT NULL,
    version INT NOT NULL DEFAULT 0,
    thread_id VARCHAR(128) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_cg_claim_claim_id UNIQUE (claim_id),
    CONSTRAINT uk_cg_claim_idempotency UNIQUE (idempotency_key)
);

CREATE TABLE cg_claim_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    claim_id VARCHAR(64) NOT NULL,
    item_id VARCHAR(64) NOT NULL,
    category VARCHAR(64) NOT NULL,
    amount DECIMAL(12, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    expense_date DATE NOT NULL,
    vendor VARCHAR(255) NOT NULL,
    description TEXT NOT NULL,
    receipt_id VARCHAR(128),
    attendees INT,
    nights INT,
    business_purpose TEXT,
    client_name VARCHAR(255),
    travel_class VARCHAR(64),
    CONSTRAINT uk_cg_item_claim_item UNIQUE (claim_id, item_id),
    CONSTRAINT fk_cg_item_claim FOREIGN KEY (claim_id) REFERENCES cg_claim (claim_id)
);

CREATE TABLE cg_review_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    claim_id VARCHAR(64) NOT NULL,
    reason TEXT NOT NULL,
    status VARCHAR(32) NOT NULL,
    assigned_to VARCHAR(128),
    decision VARCHAR(32),
    comment TEXT,
    version INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_cg_review_task_task_id UNIQUE (task_id),
    CONSTRAINT fk_cg_review_task_claim FOREIGN KEY (claim_id) REFERENCES cg_claim (claim_id)
);

CREATE INDEX idx_cg_review_task_claim ON cg_review_task (claim_id);
CREATE INDEX idx_cg_review_task_status ON cg_review_task (status);

CREATE TABLE cg_audit_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    claim_id VARCHAR(64) NOT NULL,
    seq INT NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    actor VARCHAR(128) NOT NULL,
    payload TEXT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    prev_hash CHAR(64) NOT NULL,
    event_hash CHAR(64) NOT NULL,
    CONSTRAINT uk_cg_audit_claim_seq UNIQUE (claim_id, seq),
    CONSTRAINT fk_cg_audit_claim FOREIGN KEY (claim_id) REFERENCES cg_claim (claim_id)
);

CREATE INDEX idx_cg_audit_claim ON cg_audit_event (claim_id);
