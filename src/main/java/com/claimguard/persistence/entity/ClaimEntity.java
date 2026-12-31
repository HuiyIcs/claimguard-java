package com.claimguard.persistence.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import java.time.Instant;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("cg_claim")
public class ClaimEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String claimId;
    private String idempotencyKey;
    private String requestHash;
    private String employeeId;
    private String department;
    private LocalDate submittedDate;
    private String notes;
    private String status;
    private Integer version;
    private String threadId;
    private String approvalRole;
    private boolean retryable;
    private boolean retryUsed;
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private Instant reviewUntil;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
