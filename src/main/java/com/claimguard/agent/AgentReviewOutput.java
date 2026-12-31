package com.claimguard.agent;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.ArrayList;
import java.util.List;

/**
 * Structured output produced by the LLM review step.
 *
 * <p>This is a JavaBean rather than a record because Spring AI Alibaba's
 * BeanOutputConverter is documented around POJOs with getters/setters.</p>
 */
public class AgentReviewOutput {

    @JsonAlias("suggested_action")
    private String suggestedAction;
    private double confidence;
    @JsonAlias("risk_level")
    private String riskLevel;
    @JsonAlias("missing_info")
    private List<String> missingInfo = new ArrayList<>();
    @JsonAlias("policy_ids")
    private List<String> policyIds = new ArrayList<>();
    private String rationale = "";
    @JsonAlias("requires_human")
    private boolean requiresHuman;

    @JsonAlias("risk_codes")
    private List<String> riskCodes = new ArrayList<>();

    public List<String> getRiskCodes() {
        return riskCodes;
    }

    public void setRiskCodes(List<String> riskCodes) {
        this.riskCodes = riskCodes == null ? new ArrayList<>() : new ArrayList<>(riskCodes);
    }

    public AgentReviewOutput() {
    }

    public String getSuggestedAction() {
        return suggestedAction;
    }

    public void setSuggestedAction(String suggestedAction) {
        this.suggestedAction = suggestedAction;
    }

    public double getConfidence() {
        return confidence;
    }

    public void setConfidence(double confidence) {
        this.confidence = confidence;
    }

    public String getRiskLevel() {
        return riskLevel;
    }

    public void setRiskLevel(String riskLevel) {
        this.riskLevel = riskLevel;
    }

    public List<String> getMissingInfo() {
        return missingInfo;
    }

    public void setMissingInfo(List<String> missingInfo) {
        this.missingInfo = missingInfo == null ? new ArrayList<>() : new ArrayList<>(missingInfo);
    }

    public List<String> getPolicyIds() {
        return policyIds;
    }

    public void setPolicyIds(List<String> policyIds) {
        this.policyIds = policyIds == null ? new ArrayList<>() : new ArrayList<>(policyIds);
    }

    public String getRationale() {
        return rationale;
    }

    public void setRationale(String rationale) {
        this.rationale = rationale == null ? "" : rationale;
    }

    public boolean isRequiresHuman() {
        return requiresHuman;
    }

    public void setRequiresHuman(boolean requiresHuman) {
        this.requiresHuman = requiresHuman;
    }
}
