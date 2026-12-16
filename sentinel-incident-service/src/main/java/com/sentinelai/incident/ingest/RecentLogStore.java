package com.sentinelai.incident.ingest;

import com.sentinelai.common.Json;
import com.sentinelai.common.LogEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Redis-backed ring buffer of the most recent logs per service. */
@Component
public class RecentLogStore {
    private static final Logger log = LoggerFactory.getLogger(RecentLogStore.class);
    private static final int MAX_PER_SERVICE = 300;

    private final StringRedisTemplate redis;

    public RecentLogStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void add(LogEvent event) {
        String key = "logs:" + event.service();
        redis.opsForList().leftPush(key, Json.toJson(event));
        redis.opsForList().trim(key, 0, MAX_PER_SERVICE - 1);
        redis.expire(key, Duration.ofHours(1));
    }

    public List<LogEvent> recent(String service, int n) {
        List<String> raw = redis.opsForList().range("logs:" + service, 0, n - 1);
        if (raw == null) return List.of();
        return raw.stream().map(s -> Json.fromJson(s, LogEvent.class)).toList();
    }

    /** WARN/ERROR logs from the last {@code window}, newest first, at most {@code max}. */
    public List<LogEvent> recentProblems(String service, Duration window, int max) {
        try {
            Instant cutoff = Instant.now().minus(window);
            return recent(service, MAX_PER_SERVICE).stream()
                    .filter(l -> !"INFO".equals(l.level()))
                    .filter(l -> l.timestamp().isAfter(cutoff))
                    .limit(max).toList();
        } catch (RuntimeException e) {
            log.warn("Could not read recent logs for {}: {}", service, e.getMessage());
            return List.of();
        }
    }
}
