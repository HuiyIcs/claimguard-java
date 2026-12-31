ALTER TABLE cg_claim ADD COLUMN retryable BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE cg_claim ADD COLUMN retry_used BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE cg_notice_read (
    staff_id VARCHAR(64) NOT NULL,
    event_id BIGINT NOT NULL,
    read_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (staff_id, event_id),
    CONSTRAINT fk_notice_event FOREIGN KEY (event_id) REFERENCES cg_audit_event(id) ON DELETE CASCADE,
    CONSTRAINT fk_notice_staff FOREIGN KEY (staff_id) REFERENCES cg_account(staff_id) ON DELETE CASCADE
);
CREATE INDEX idx_claim_stage ON cg_claim (status, approval_role, department);
