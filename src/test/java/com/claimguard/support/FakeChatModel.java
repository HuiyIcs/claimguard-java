package com.claimguard.support;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Deterministic test double: first call returns a tool call, then a final JSON
 * response. This lets tests exercise the real ReactAgent loop without an API key.
 */
public class FakeChatModel implements ChatModel {

    private final String toolCallName;
    private final String toolCallArguments;
    private final String finalResponse;
    private String scriptedResponse;
    private Runnable firstCall = () -> {};

    public void onFirstCall(Runnable hook) {
        firstCall = hook;
    }

    public void respondWith(String response) {
        scriptedResponse = response;
    }
    private final AtomicInteger calls = new AtomicInteger();
    private final List<Prompt> prompts = new CopyOnWriteArrayList<>();

    public FakeChatModel(String finalResponse) {
        this(finalResponse, "get_claim", "{\"claimId\":\"CLM-0001\"}");
    }

    public FakeChatModel(String finalResponse, String toolCallName, String toolCallArguments) {
        this.finalResponse = finalResponse;
        this.toolCallName = toolCallName;
        this.toolCallArguments = toolCallArguments;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        prompts.add(prompt);
        int call = calls.incrementAndGet();
        if (call == 1) firstCall.run();
        if (call == 1 && toolCallName != null) {
            AssistantMessage message = AssistantMessage.builder()
                    .content("")
                    .toolCalls(List.of(new AssistantMessage.ToolCall(
                            "call-1", "function", toolCallName, toolCallArguments
                    )))
                    .build();
            return new ChatResponse(List.of(new Generation(
                    message,
                    ChatGenerationMetadata.builder().finishReason("tool_calls").build()
            )));
        }
        AssistantMessage message = new AssistantMessage(scriptedResponse == null ? finalResponse : scriptedResponse);
        return new ChatResponse(List.of(new Generation(
                message,
                ChatGenerationMetadata.builder().finishReason("stop").build()
        )));
    }

    @Override
    public ChatOptions getDefaultOptions() {
        return ChatOptions.builder().build();
    }

    public int callCount() {
        return calls.get();
    }

    public List<Prompt> prompts() {
        return List.copyOf(prompts);
    }

    public void reset() {
        firstCall = () -> {};
        scriptedResponse = null;
        calls.set(0);
        prompts.clear();
    }
}
