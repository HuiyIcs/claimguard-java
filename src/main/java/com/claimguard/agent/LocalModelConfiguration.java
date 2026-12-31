package com.claimguard.agent;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("local")
public class LocalModelConfiguration {
    @Bean
    OllamaChatModel localChatModel(ObservationRegistry observations,
            @org.springframework.beans.factory.annotation.Value("${claimguard.ollama-chat-port:11434}") int port) {
        return OllamaChatModel.builder()
                .ollamaApi(OllamaApi.builder().baseUrl("http://127.0.0.1:" + port).build())
                .observationRegistry(observations)
                .defaultOptions(OllamaChatOptions.builder().model("qwen3:4b-instruct-2507-q4_K_M")
                        .temperature(0.0).numCtx(8192).numPredict(1024).build())
                .build();
    }
}
