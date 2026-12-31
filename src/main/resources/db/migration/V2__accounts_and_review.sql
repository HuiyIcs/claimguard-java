CREATE TABLE cg_account (
    staff_id VARCHAR(64) PRIMARY KEY,
    login_name VARCHAR(48) NOT NULL UNIQUE,
    full_name VARCHAR(64) NOT NULL,
    department VARCHAR(128) NOT NULL,
    role_code VARCHAR(20) NOT NULL,
    pass_hash VARCHAR(100) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    revision INT NOT NULL DEFAULT 0
);

ALTER TABLE cg_claim ADD COLUMN approval_role VARCHAR(20);
UPDATE cg_claim SET approval_role='FINANCE' WHERE status='pending_human_review';
CREATE INDEX idx_claim_department ON cg_claim(department,approval_role);
CREATE INDEX idx_claim_employee ON cg_claim(employee_id,created_at);

CREATE TABLE cg_receipt (
    receipt_key VARCHAR(36) PRIMARY KEY,
    claim_id VARCHAR(64) NOT NULL,
    item_id VARCHAR(64) NOT NULL,
    revision INT NOT NULL,
    media_type VARCHAR(32) NOT NULL,
    content_hash CHAR(64) NOT NULL,
    image_bytes MEDIUMBLOB NOT NULL,
    UNIQUE (claim_id,item_id,revision),
    FOREIGN KEY (claim_id) REFERENCES cg_claim(claim_id)
);

CREATE TABLE cg_inference (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    model_name VARCHAR(128) NOT NULL,
    duration_ms BIGINT NOT NULL,
    prompt_tokens INT,
    completion_tokens INT,
    succeeded BOOLEAN NOT NULL,
    recorded_at TIMESTAMP(6) NOT NULL
);
