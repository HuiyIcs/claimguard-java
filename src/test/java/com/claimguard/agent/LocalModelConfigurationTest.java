package com.claimguard.agent;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"spring.ai.dashscope.api-key=", "claimguard.agent.enabled=true"})
@ActiveProfiles({"test", "local"})
class LocalModelConfigurationTest {
    @Test
    void localUsesOnlyOllamaWithoutCloudCredentials(@Autowired Map<String, ChatModel> models) {
        assertEquals(1, models.size());
        var model = assertInstanceOf(OllamaChatModel.class, models.get("localChatModel"));
        assertEquals("qwen3:4b-instruct-2507-q4_K_M", model.getDefaultOptions().getModel());
    }
}
