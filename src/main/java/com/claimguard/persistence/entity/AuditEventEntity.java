package com.claimguard.persistence.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("cg_audit_event")
public class AuditEventEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String claimId;
    private Integer seq;
    private String eventType;
    private String actor;
    private String payload;
    private LocalDateTime createdAt;
    private String prevHash;
    private String eventHash;
}
