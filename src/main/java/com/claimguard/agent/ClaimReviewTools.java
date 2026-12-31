package com.claimguard.agent;

import com.claimguard.domain.Claim;
import com.alibaba.cloud.ai.graph.agent.tools.ToolContextHelper;
import org.springframework.ai.chat.model.ToolContext;
import com.claimguard.domain.PolicyHit;
import com.claimguard.policy.HybridSearch;
import com.claimguard.service.ClaimService;
import com.claimguard.support.JsonSupport;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only tools exposed to the expense-review Agent.
 *
 * <p>These methods intentionally do not include approval or mutation tools.
 * The model produces advice; the Java backend applies deterministic guardrails
 * and records human decisions.</p>
 */
@Component
public class ClaimReviewTools {

    public static final String REVIEW_CLAIM = "claimguard.review.claimId";

    private final ClaimService claimService;
    private final HybridSearch policyRetriever;

    public ClaimReviewTools(ClaimService claimService, HybridSearch policyRetriever) {
        this.claimService = claimService;
        this.policyRetriever = policyRetriever;
    }

    // Only the workflow supplies the scope. The model supplies the requested ID.
    private Claim currentClaim(String claimId, ToolContext context) {
        if (context == null || claimId == null || ToolContextHelper.getConfig(context)
                .flatMap(config -> config.metadata(REVIEW_CLAIM))
                .filter(claimId::equals).isEmpty()) {
            throw new SecurityException("工具只能读取本次审核的报销单");
        }
        return claimService.getClaim(claimId).claim();
    }

    @Tool(name = "get_claim", description = "根据 claim_id 读取报销单和所有行项目。审核前必须先调用。")
    public String getClaim(
            @ToolParam(description = "报销单编号，例如 CLM-0001") String claimId,
            ToolContext context
    ) {
        return JsonSupport.canonicalJson(currentClaim(claimId, context));
    }

    @Tool(name = "search_policy", description = "检索公司费用制度。返回 policy_id、标题和条款正文，用于判断制度依据。")
    public String searchPolicy(
            @ToolParam(description = "检索问题，例如：餐饮每人每餐标准、住宿每晚上限、发票要求") String query, ToolContext context
    ) {
        var evidence = ToolContextHelper.getConfig(context).flatMap(config -> config.metadata(ReviewEvidence.KEY))
                .filter(ReviewEvidence.class::isInstance).map(ReviewEvidence.class::cast)
                .orElseThrow(() -> new SecurityException("缺少当前报销单的制度范围"));
        List<PolicyHit> hits = evidence.select(policyRetriever.ranked(query));
        return JsonSupport.canonicalJson(hits);
    }

    @Tool(name = "calculate_totals", description = "汇总指定报销单的总额和行项目数量，金额计算以此工具结果为准。")
    public String calculateTotals(
            @ToolParam(description = "报销单编号，例如 CLM-0001") String claimId,
            ToolContext context
    ) {
        Claim claim = currentClaim(claimId, context);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("claim_id", claim.claimId());
        result.put("total_amount", claim.totalAmount().toPlainString());
        result.put("item_count", claim.items().size());
        result.put("currency", "CNY");
        return JsonSupport.canonicalJson(result);
    }
}
