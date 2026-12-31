package com.claimguard.persistence.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("cg_claim_item")
public class ClaimItemEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String claimId;
    private String itemId;
    private String category;
    private BigDecimal amount;
    private String currency;
    private LocalDate expenseDate;
    private String vendor;
    private String description;
    private String receiptId;
    private Integer attendees;
    private Integer nights;
    private String businessPurpose;
    private String clientName;
    private String travelClass;
}
