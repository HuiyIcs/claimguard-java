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
@TableName("cg_review_task")
public class ReviewTaskEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String taskId;
    private String claimId;
    private String reason;
    private String status;
    private String assignedTo;
    private String decision;
    private String comment;
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
