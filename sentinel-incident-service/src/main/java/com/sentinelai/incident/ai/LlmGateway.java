package com.sentinelai.incident.ai;

import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Single choke point for LLM calls (Spring AI ChatClient). If the model is disabled or a call fails,
 * the caller-supplied deterministic fallback is used so incident handling never stops.
 */
@Component
public class LlmGateway {
    private static final Logger log = LoggerFactory.getLogger(LlmGateway.class);

    private final ChatClient chat;
    private final boolean enabled;

    public LlmGateway(ChatClient.Builder builder, @Value("${sentinel.ai.enabled:true}") boolean enabled) {
        this.chat = builder.build();
        this.enabled = enabled;
    }

    public <T> T structured(String system, String user, Class<T> type, Supplier<T> fallback) {
        if (!enabled) return fallback.get();
        try {
            T result = chat.prompt()
                    .system(system)
                    .user(u -> u.text("{input}").param("input", user))
                    .call()
                    .entity(type);
            return result != null ? result : fallback.get();
        } catch (Exception e) {
            log.warn("LLM call failed ({}), using heuristic fallback", e.getMessage());
            return fallback.get();
        }
    }

    public String text(String system, String user, Supplier<String> fallback) {
        if (!enabled) return fallback.get();
        try {
            String result = chat.prompt()
                    .system(system)
                    .user(u -> u.text("{input}").param("input", user))
                    .call()
                    .content();
            return result == null || result.isBlank() ? fallback.get() : result.trim();
        } catch (Exception e) {
            log.warn("LLM call failed ({}), using heuristic fallback", e.getMessage());
            return fallback.get();
        }
    }
}
