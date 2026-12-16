package com.sentinelai.incident.ai;

import com.sentinelai.common.LogEvent;
import com.sentinelai.incident.ai.Models.LogAnalysis;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** AI-powered log analysis: clusters noisy WARN/ERROR logs into patterns and a suspected source. */
@Service
public class LogAnalysisService {
    private static final String SYSTEM = """
            You are a senior site reliability engineer analysing production logs.
            You receive WARN/ERROR logs grouped by service. Summarise what is going wrong in 2-4 sentences,
            list the distinct error patterns (normalise numbers and ids, at most 6) and name the single
            service whose own logs look like the original source of failure rather than a symptom of a
            dependency. Respond only with the requested JSON fields: summary, errorPatterns, suspectedService.
            """;

    private final LlmGateway llm;

    public LogAnalysisService(LlmGateway llm) {
        this.llm = llm;
    }

    public LogAnalysis analyze(Map<String, List<LogEvent>> logsByService) {
        String text = logsByService.entrySet().stream()
                .filter(e -> !e.getValue().isEmpty())
                .map(e -> "## " + e.getKey() + "\n" + e.getValue().stream()
                        .map(l -> "[" + l.level() + "] " + l.message())
                        .collect(Collectors.joining("\n")))
                .collect(Collectors.joining("\n\n"));
        if (text.isBlank()) {
            return new LogAnalysis("No WARN/ERROR logs were found in the recent window.", List.of(), null);
        }
        return llm.structured(SYSTEM, text, LogAnalysis.class, () -> heuristic(logsByService));
    }

    static LogAnalysis heuristic(Map<String, List<LogEvent>> logs) {
        Map<String, Long> patterns = logs.entrySet().stream()
                .flatMap(e -> e.getValue().stream().map(l -> e.getKey() + ": " + l.message().replaceAll("\\d+", "#")))
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        List<String> top = patterns.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(5).map(e -> e.getKey() + " (x" + e.getValue() + ")").toList();
        String suspected = logs.entrySet().stream()
                .max((a, b) -> Long.compare(errors(a.getValue()), errors(b.getValue())))
                .map(Map.Entry::getKey).orElse(null);
        long total = logs.values().stream().mapToLong(List::size).sum();
        return new LogAnalysis("Heuristic analysis: " + total + " WARN/ERROR log lines across " + logs.size()
                + " services; the most error-heavy service is " + suspected + ".", top, suspected);
    }

    private static long errors(List<LogEvent> l) {
        return l.stream().filter(x -> "ERROR".equals(x.level())).count();
    }
}
