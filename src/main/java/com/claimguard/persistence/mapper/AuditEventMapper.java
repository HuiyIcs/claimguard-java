package com.claimguard.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.claimguard.persistence.entity.AuditEventEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AuditEventMapper extends BaseMapper<AuditEventEntity> {

    @Select("""
            SELECT * FROM cg_audit_event
            WHERE claim_id = #{claimId}
            ORDER BY seq DESC
            LIMIT 1
            """)
    AuditEventEntity selectLast(@Param("claimId") String claimId);

    @Select("""
            SELECT * FROM cg_audit_event
            WHERE claim_id = #{claimId}
            ORDER BY seq
            """)
    List<AuditEventEntity> selectByClaimOrderBySeq(@Param("claimId") String claimId);
}
