package com.sentinelai.incident.rag;

import com.sentinelai.incident.ai.LlmGateway;
import com.sentinelai.incident.ai.Prompts;
import com.sentinelai.incident.domain.Incident;
import java.util.List;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

/** RAG-based incident investigation: answers operator questions grounded in runbooks and past incidents. */
@Service
public class InvestigationService {
    public record InvestigationAnswer(String answer, List<String> sources) {}

    private static final String SYSTEM = """
            You are an incident investigation assistant. Answer the operator's question using the incident
            facts and the retrieved knowledge base documents. If the documents do not cover it, say so.
            Be concise and actionable, and cite document names in square brackets, e.g. [runbook-x.md].
            """;

    private final KnowledgeBase knowledge;
    private final LlmGateway llm;

    public InvestigationService(KnowledgeBase knowledge, LlmGateway llm) {
        this.knowledge = knowledge;
        this.llm = llm;
    }

    public InvestigationAnswer investigate(Incident inc, String question) {
        List<Document> docs = knowledge.retrieve(question + " " + inc.rootCause, 5);
        String user = """
                INCIDENT: %s (severity %s, status %s)
                AFFECTED SERVICES: %s
                ROOT CAUSE (%s): %s
                LOG ANALYSIS: %s

                KNOWLEDGE BASE:
                %s

                QUESTION: %s
                """.formatted(inc.title, inc.severity, inc.status, inc.affectedServices, inc.rootCauseService,
                inc.rootCause, inc.logAnalysis, Prompts.documents(docs), question);
        String answer = llm.text(SYSTEM, user, () -> fallback(docs));
        List<String> sources = docs.stream()
                .map(d -> String.valueOf(d.getMetadata().getOrDefault("source", "unknown"))).distinct().toList();
        return new InvestigationAnswer(answer, sources);
    }

    private static String fallback(List<Document> docs) {
        if (docs.isEmpty()) return "No relevant knowledge base documents were found and the LLM is unavailable.";
        StringBuilder sb = new StringBuilder("LLM unavailable. Most relevant knowledge base excerpts:\n");
        for (Document d : docs) {
            String t = d.getText() == null ? "" : d.getText();
            sb.append("- [").append(d.getMetadata().getOrDefault("source", "unknown")).append("] ")
              .append(t.substring(0, Math.min(300, t.length())).replace('\n', ' ')).append("\n");
        }
        return sb.toString();
    }
}
