package com.claimguard.agent;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.hook.modelcalllimit.ModelCallLimitHook;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.claimguard.policy.PolicyStore;
import com.claimguard.rules.GuardrailEngine;
import com.claimguard.rules.RuleEngine;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Configuration
public class ClaimAgentConfiguration {

    @Bean
    public PolicyStore policyStore() {
        return PolicyStore.loadDefault();
    }

    @Bean
    public com.claimguard.policy.PolicyRetriever policyRetriever(PolicyStore policyStore) {
        return new com.claimguard.policy.PolicyRetriever(policyStore);
    }

    @Bean
    public RuleEngine ruleEngine(PolicyStore policyStore) {
        return new RuleEngine(policyStore);
    }

    @Bean
    public GuardrailEngine guardrailEngine() {
        return new GuardrailEngine();
    }

    @Bean
    public MemorySaver checkpointSaver(org.springframework.data.redis.core.StringRedisTemplate redis,
            @org.springframework.beans.factory.annotation.Value("${claimguard.redis.enabled:false}") boolean enabled) {
        return enabled?new RedisCheckpoints(redis):new MemorySaver();
    }

    @Bean
    public ReactAgent claimReviewAgent(ChatModel chatModel, ClaimReviewTools tools,MemorySaver saver) throws IOException {
        String systemPrompt = new ClassPathResource("prompts/claim_review_system.txt")
                .getContentAsString(StandardCharsets.UTF_8);
        return ReactAgent.builder()
                .name("claim_review_agent")
                .description("企业费用报销审核 Agent")
                .model(chatModel)
                .methodTools(tools)
                .systemPrompt(systemPrompt)
                .outputType(AgentReviewOutput.class)
                .hooks(ModelCallLimitHook.builder().runLimit(5)
                        .exitBehavior(ModelCallLimitHook.ExitBehavior.ERROR).build())
                .maxParallelTools(1)
                .toolExecutionTimeout(Duration.ofSeconds(110))
                .saver(saver)
                .enableLogging(false)
                .build();
    }
}
