package com.claimguard.service;

import com.claimguard.security.Directory;
import com.claimguard.support.JsonSupport;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/** Reuse committed events. Role queues follow the current directory, not recipients frozen at submission. */
@Service
public class InboxService {
    public record Notice(long id, String claimId, String title, LocalDateTime createdAt, boolean unread) {}
    public record Gap(String role, String department, int pending) {}
    private final JdbcTemplate db;
    private final Directory directory;

    public InboxService(JdbcTemplate db, Directory directory) {
        this.db = db;
        this.directory = directory;
    }

    private static final String EVENTS = """
            SELECT e.id, e.claim_id, e.event_type, e.payload, e.created_at, r.event_id,
                   c.status, c.approval_role, c.department
              FROM cg_audit_event e JOIN cg_claim c ON c.claim_id = e.claim_id
              LEFT JOIN cg_notice_read r ON r.event_id = e.id AND r.staff_id = ?
             WHERE ( (? = 'EMPLOYEE' AND c.employee_id = ?)
                OR (c.employee_id <> ? AND e.seq = (SELECT MAX(x.seq) FROM cg_audit_event x WHERE x.claim_id=c.claim_id)
                     AND ( (c.status = 'received' AND ? = 'FINANCE')
                        OR (c.status = 'pending_human_review' AND c.approval_role = ?
                            AND (c.approval_role <> 'MANAGER' OR c.department = ?)) )))
            """;

    public List<Notice> list(String staffId, Long noticeId) {
        var user = directory.find(staffId);
        if (user == null || !user.active()) throw new AccessDeniedException("账号不可用");
        var role = user.role();
        String tail = noticeId == null ? " ORDER BY e.id DESC" : " AND e.id = ?";
        Object[] args = noticeId == null
                ? new Object[]{staffId, role, staffId, staffId, role, role, user.department()}
                : new Object[]{staffId, role, staffId, staffId, role, role, user.department(), noticeId};
        return db.query(EVENTS + tail, (rs, index) -> {
            String title;
            if (role.equals("EMPLOYEE")) {
                title = employeeTitle(rs.getString("event_type"), rs.getString("payload"));
            } else if (rs.getString("status").equals("received")) {
                title = "新单待智能审核";
            } else {
                title = switch (role) {
                    case "MANAGER" -> "请完成部门初审";
                    case "DIRECTOR" -> "请完成大额终审";
                    default -> "请处理财务复核";
                };
            }
            return new Notice(rs.getLong("id"), rs.getString("claim_id"), title,
                    rs.getTimestamp("created_at").toLocalDateTime(), rs.getObject("event_id") == null);
        }, args);
    }

    private String employeeTitle(String type, String payload) {
        return switch (type) {
            case "claim_submitted" -> "申请已提交，等待财务审核";
            case "claim_resubmitted" -> "已重新提交，等待审核";
            case "claim_withdrawn" -> "申请已撤回，可修改后重提";
            case "review_retried" -> "财务已重新发起审核";
            default -> {
                var event = JsonSupport.parseMap(payload);
                yield switch (String.valueOf(event.get("to_status"))) {
                    case "needs_info" -> "请补充材料后重新提交";
                    case "auto_approved", "approved" -> "报销申请已通过";
                    case "rejected" -> "报销申请已驳回";
                    case "pending_human_review" -> type.equals("human_decision")
                            ? "部门初审已通过，等待终审" : "申请已转人工复核";
                    default -> "申请进度已更新";
                };
            }
        };
    }

    public void markRead(String staffId, long id) {
        if (list(staffId, id).isEmpty()) throw new AccessDeniedException("消息不可见或任务已移交");
        try {
            db.update("INSERT INTO cg_notice_read(staff_id,event_id) VALUES(?,?)", staffId, id);
        } catch (DuplicateKeyException alreadyRead) {
            // Concurrent tabs may acknowledge the same event.
        }
    }

    public List<Gap> gaps() {
        // No claim data or applicant identifiers are exposed to administrators.
        return db.query("""
                SELECT q.required_role, q.scope_dept, COUNT(*) AS pending
                FROM (
                    SELECT employee_id, CASE WHEN status='received' THEN 'FINANCE' ELSE approval_role END AS required_role,
                           CASE WHEN approval_role='MANAGER' THEN department ELSE '' END AS scope_dept
                      FROM cg_claim WHERE status IN ('received','pending_human_review')
                ) q
                WHERE NOT EXISTS (SELECT 1 FROM cg_account a WHERE a.active=TRUE
                  AND a.role_code=q.required_role AND a.staff_id<>q.employee_id
                  AND (q.required_role<>'MANAGER' OR a.department=q.scope_dept))
                GROUP BY q.required_role, q.scope_dept ORDER BY pending DESC
                """, (rs, n) -> new Gap(rs.getString(1), rs.getString(2), rs.getInt(3)));
    }
}

