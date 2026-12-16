package com.sentinelai.incident.ai;

import com.sentinelai.common.AnomalyEvent;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.ai.document.Document;

/** Helpers that render domain objects as compact prompt text. */
public final class Prompts {
    private Prompts() {}

    public static String anomalies(List<AnomalyEvent> anomalies) {
        if (anomalies.isEmpty()) return "(none)";
        return anomalies.stream()
                .sorted(Comparator.comparingDouble(AnomalyEvent::score).reversed())
                .limit(15)
                .map(a -> String.format("- %s %s=%.3f (expected ~%.3f, z=%.1f, %s) at %s",
                        a.service(), a.metric(), a.value(), a.expected(), a.score(), a.severity(), a.timestamp()))
                .collect(Collectors.joining("\n"));
    }

    public static String documents(List<Document> docs) {
        if (docs.isEmpty()) return "(no knowledge base context available)";
        return docs.stream()
                .map(d -> "### " + d.getMetadata().getOrDefault("source", "unknown") + "\n" + d.getText())
                .collect(Collectors.joining("\n\n"));
    }
}
