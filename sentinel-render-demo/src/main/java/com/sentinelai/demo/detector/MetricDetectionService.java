package com.sentinelai.demo.detector;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.stereotype.Service;

@Service
public class MetricDetectionService {

    private final ConcurrentMap<String, EwmaDetector> detectors = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Instant> cooldowns = new ConcurrentHashMap<>();

    public DetectionResult observe(String service, String metric, double value) {
        if (service == null || service.isBlank() ||
                metric == null || metric.isBlank() ||
                !Double.isFinite(value)) {
            throw new IllegalArgumentException("Valid service, metric and finite value are required");
        }

        String key = service + "|" + metric;

        EwmaDetector detector = detectors.computeIfAbsent(
                key, ignored -> new EwmaDetector(0.2, 3.0, 20, 3));

        EwmaDetector.Result result = detector.observe(value);

        if (!result.anomaly()) {
            return new DetectionResult(false, result.zScore(),
                    result.expected(), "NONE");
        }

        Instant now = Instant.now();
        Instant previous = cooldowns.putIfAbsent(key, now);

        if (previous != null) {
            if (previous.plusSeconds(30).isAfter(now)) {
                return new DetectionResult(false, result.zScore(),
                        result.expected(), "COOLDOWN");
            }
            cooldowns.replace(key, previous, now);
        }

        String severity = result.zScore() >= 20 ? "CRITICAL"
                : result.zScore() >= 10 ? "HIGH"
                : result.zScore() >= 5 ? "MEDIUM" : "LOW";

        return new DetectionResult(true, result.zScore(),
                result.expected(), severity);
    }

    public record DetectionResult(
            boolean anomaly,
            double zScore,
            double expected,
            String severity) {}
}