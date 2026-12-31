package com.claimguard.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.claimguard.domain.ReceiptUse;
import com.claimguard.persistence.entity.ClaimItemEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ClaimItemMapper extends BaseMapper<ClaimItemEntity> {

    @Select("""
            <script>
            SELECT i.receipt_id, i.claim_id
            FROM cg_claim_item i
            JOIN cg_claim c ON c.claim_id = i.claim_id
            WHERE i.receipt_id IN
              <foreach collection="receiptIds" item="receipt" open="(" separator="," close=")">
                #{receipt}
              </foreach>
              AND i.claim_id != #{excludeClaimId}
              AND c.status IN ('received', 'needs_info', 'pending_human_review', 'auto_approved', 'approved')
            </script>
            """)
    List<ReceiptUse> findReceiptUses(@Param("receiptIds") List<String> receiptIds,
                                     @Param("excludeClaimId") String excludeClaimId);
}
