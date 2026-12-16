package com.sentinelai.detector;

import com.sentinelai.common.AnomalyEvent;
import com.sentinelai.common.Json;
import com.sentinelai.common.MetricEvent;
import com.sentinelai.common.Severity;
import com.sentinelai.common.Topics;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
public class DetectionService {
    private static final Logger log = LoggerFactory.getLogger(DetectionService.class);

    private final DetectorProperties props;
    private final KafkaTemplate<String, String> kafka;
    private final StringRedisTemplate redis;
    private final MeterRegistry registry;
    private final Map<String, EwmaDetector> detectors = new ConcurrentHashMap<>();
    private final AtomicLong samples = new AtomicLong();

    public DetectionService(DetectorProperties props, KafkaTemplate<String, String> kafka,
                            StringRedisTemplate redis, MeterRegistry registry) {
        this.props = props;
        this.kafka = kafka;
        this.redis = redis;
        this.registry = registry;
    }

    @KafkaListener(topics = Topics.METRICS, groupId = "sentinel-detector")
    public void onMetric(String payload) {
        MetricEvent m;
        try {
            m = Json.fromJson(payload, MetricEvent.class);
        } catch (RuntimeException e) {
            log.warn("Skipping malformed metric payload: {}", e.getMessage());
            return;
        }
        EwmaDetector detector = detectors.computeIfAbsent(m.service() + "|" + m.metric(),
                k -> new EwmaDetector(props.alpha(), props.zThreshold(), props.warmupSamples(), props.consecutiveBreaches()));
        EwmaDetector.Result r = detector.observe(m.value());

        if (samples.incrementAndGet() % 10 == 0) {
            cacheBaseline(m, r);
        }
        if (r.anomaly() && acquireCooldown(m)) {
            publish(m, r);
        }
    }

    private void publish(MetricEvent m, EwmaDetector.Result r) {
        AnomalyEvent event = new AnomalyEvent(UUID.randomUUID().toString(), m.service(), m.metric(),
                m.value(), r.expected(), r.zScore(), severity(m, r.zScore()), Instant.now());
        kafka.send(Topics.ANOMALIES, m.service(), Json.toJson(event));
        registry.counter("sentinel.anomalies.detected", "service", m.service(), "metric", m.metric()).increment();
        log.warn("ANOMALY {} {}={} expected~{} z={} severity={}", m.service(), m.metric(),
                round(m.value()), round(r.expected()), round(r.zScore()), event.severity());
    }

    static Severity severity(MetricEvent m, double z) {
        if ("error_rate".equals(m.metric()) && m.value() >= 0.9) return Severity.CRITICAL;
        if (z >= 20) return Severity.CRITICAL;
        if (z >= 10) return Severity.HIGH;
        if (z >= 5) return Severity.MEDIUM;
        return Severity.LOW;
    }

    /** Redis SET NX with TTL: at most one anomaly per service+metric per cooldown window. */
    private boolean acquireCooldown(MetricEvent m) {
        try {
            Boolean acquired = redis.opsForValue().setIfAbsent(
                    "cooldown:" + m.service() + ":" + m.metric(), "1", Duration.ofSeconds(props.cooldownSeconds()));
            return Boolean.TRUE.equals(acquired);
        } catch (RuntimeException e) {
            log.warn("Redis unavailable, skipping cooldown: {}", e.getMessage());
            return true;
        }
    }

    private void cacheBaseline(MetricEvent m, EwmaDetector.Result r) {
        try {
            redis.opsForHash().put("baseline:" + m.service(), m.metric(), String.format("%.4f", r.expected()));
        } catch (RuntimeException e) {
            log.debug("Could not cache baseline: {}", e.getMessage());
        }
    }

    private static String round(double v) {
        return String.format("%.3f", v);
    }
}
