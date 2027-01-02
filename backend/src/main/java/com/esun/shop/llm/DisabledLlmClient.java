package com.esun.shop.llm;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * {@code llm.provider=none}: the shop runs without the support assistant (task 123). The bean exists so everything that
 * depends on {@link LlmClient} still starts; callers check {@link #isDisabled()} and skip their work. The model methods
 * only fail if a caller forgets to, and do so as an {@link LlmException} so a product write still succeeds.
 */
@Component
@ConditionalOnProperty(name = "llm.provider", havingValue = "none")
public class DisabledLlmClient implements LlmClient {

    @Override
    public boolean isDisabled() {
        return true;
    }

    @Override
    public String chat(String systemPrompt, String userPrompt) {
        throw new LlmDisabledException();
    }

    @Override
    public ChatResult chatWithTools(List<ChatMessage> messages, List<ToolSpec> tools) {
        throw new LlmDisabledException();
    }

    @Override
    public float[] embed(String text) {
        throw new LlmDisabledException();
    }

    @Override
    public String embedModel() {
        return "none";
    }

    private static final class LlmDisabledException extends LlmException {
        private LlmDisabledException() {
            super("AI 客服未啟用（llm.provider=none）");
        }
    }
}
