package com.claimguard.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.claimguard.persistence.entity.ClaimEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface ClaimMapper extends BaseMapper<ClaimEntity> {

    // Only retries get a fresh checkpoint namespace. Neither the token nor the deadline is public.
    @Update("""
            UPDATE cg_claim
            SET thread_id = CASE WHEN review_until IS NULL THEN thread_id
                                 ELSE CONCAT(claim_id, ':v', version, ':r', #{retryId}) END,
                review_token = #{token},
                review_until = TIMESTAMPADD(SECOND, #{seconds}, CURRENT_TIMESTAMP(6))
            WHERE claim_id = #{claimId} AND status = 'received'
              AND (review_until IS NULL OR review_until <= CURRENT_TIMESTAMP(6))
            """)
    int acquireReview(@Param("claimId") String claimId, @Param("token") String token,
                      @Param("seconds") int seconds, @Param("retryId") String retryId);

    // A non-null expired deadline tells a retry to discard any partial Agent history.
    @Update("""
            UPDATE cg_claim SET review_token = NULL, review_until = CURRENT_TIMESTAMP(6)
            WHERE claim_id = #{claimId} AND review_token = #{token} AND status = 'received'
            """)
    int releaseReview(@Param("claimId") String claimId, @Param("token") String token);

    @Update("""
            UPDATE cg_claim SET status = #{newStatus}, approval_role = #{role}, retryable = #{retryable},
                version = version + 1, updated_at = #{updatedAt}, review_token = NULL, review_until = NULL
            WHERE claim_id = #{claimId} AND status = 'received' AND version = #{version}
              AND review_token = #{token} AND review_until > CURRENT_TIMESTAMP(6)
            """)
    int finishReview(@Param("claimId") String claimId, @Param("version") int version,
                     @Param("token") String token, @Param("newStatus") String newStatus,
                     @Param("role") String role, @Param("updatedAt") LocalDateTime updatedAt,
                     @Param("retryable") boolean retryable);

    @Update("""
            UPDATE cg_claim SET status = 'withdrawn', version = version + 1, updated_at = #{at},
                approval_role = NULL, retryable = FALSE, review_token = NULL, review_until = NULL
            WHERE claim_id = #{id} AND employee_id = #{employee} AND version = #{version}
              AND status IN ('received', 'pending_human_review', 'needs_info')
              AND (review_until IS NULL OR review_until <= CURRENT_TIMESTAMP(6))
            """)
    int withdraw(@Param("id") String id, @Param("employee") String employee,
                 @Param("version") int version, @Param("at") LocalDateTime at);

    @Update("""
            UPDATE cg_claim SET status = 'received', version = version + 1, updated_at = #{at},
                thread_id = #{thread}, approval_role = NULL, retryable = FALSE, retry_used = TRUE
            WHERE claim_id = #{id} AND status = 'pending_human_review' AND version = #{version}
              AND retryable = TRUE AND retry_used = FALSE
            """)
    int reopenFailedReview(@Param("id") String id, @Param("version") int version,
                           @Param("thread") String thread, @Param("at") LocalDateTime at);

    @Select("SELECT * FROM cg_claim WHERE claim_id = #{claimId} FOR UPDATE")
    ClaimEntity selectForUpdate(String claimId);

    @Update("""
            UPDATE cg_claim
            SET status = #{newStatus}, approval_role = #{role}, retryable = FALSE,
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE claim_id = #{claimId}
              AND version = #{expectedVersion}
              AND status = #{expectedStatus}
            """)
    int updateStatusIfVersion(
            @Param("claimId") String claimId,
            @Param("expectedVersion") int expectedVersion,
            @Param("expectedStatus") String expectedStatus,
            @Param("newStatus") String newStatus,
            @Param("role") String role,
            @Param("updatedAt") LocalDateTime updatedAt
    );
}
