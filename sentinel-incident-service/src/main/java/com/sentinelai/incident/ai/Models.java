package com.sentinelai.incident.ai;

import com.sentinelai.common.ActionType;
import com.sentinelai.common.RiskLevel;
import java.util.List;

/** Structured outputs requested from the LLM (and produced by heuristic fallbacks). */
public final class Models {
    private Models() {}

    public record LogAnalysis(String summary, List<String> errorPatterns, String suspectedService) {}

    public record RootCause(String service, String cause, double confidence, List<String> evidence) {}

    public record Proposal(ActionType type, String targetService, String description, String rationale, RiskLevel risk) {}

    public record Proposals(List<Proposal> actions) {}
}
