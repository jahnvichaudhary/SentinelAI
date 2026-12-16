package com.sentinelai.incident.rag;

import com.sentinelai.incident.domain.Incident;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

/** RAG knowledge base on pgvector: runbooks + resolved incidents, searched by embedding similarity. */
@Component
public class KnowledgeBase {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeBase.class);

    private final VectorStore store;
    private volatile boolean seeded;

    public KnowledgeBase(VectorStore store) {
        this.store = store;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seedOnStartup() {
        ensureSeeded();
    }

    public synchronized void ensureSeeded() {
        if (seeded) return;
        try {
            List<Document> docs = new ArrayList<>();
            for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath:knowledge/*.md")) {
                String name = r.getFilename();
                String text = StreamUtils.copyToString(r.getInputStream(), StandardCharsets.UTF_8);
                String id = UUID.nameUUIDFromBytes(("kb:" + name).getBytes(StandardCharsets.UTF_8)).toString();
                String type = name != null && name.startsWith("past-incident") ? "past-incident" : "runbook";
                docs.add(new Document(id, text, Map.of("source", String.valueOf(name), "type", type)));
            }
            store.add(docs); // upsert by deterministic id
            seeded = true;
            log.info("Knowledge base seeded with {} documents", docs.size());
        } catch (IOException | RuntimeException e) {
            log.warn("Knowledge base seeding failed (will retry on next use): {}", e.getMessage());
        }
    }

    public List<Document> retrieve(String query, int topK) {
        ensureSeeded();
        try {
            return store.similaritySearch(SearchRequest.builder().query(query).topK(topK).build());
        } catch (RuntimeException e) {
            log.warn("Vector search failed, continuing without RAG context: {}", e.getMessage());
            return List.of();
        }
    }

    /** Learn from resolved incidents so future investigations can retrieve them. */
    public void indexIncident(Incident inc) {
        try {
            String text = "# Past incident: " + inc.title + "\nAffected: " + inc.affectedServices
                    + "\nRoot cause (" + inc.rootCauseService + "): " + inc.rootCause
                    + "\nActions: " + inc.remediations.stream()
                    .map(a -> a.type + " on " + a.targetService + " [" + a.status + "] " + a.executionResult).toList();
            store.add(List.of(new Document(inc.id.toString(), text,
                    Map.of("source", "incident:" + inc.id, "type", "past-incident"))));
        } catch (RuntimeException e) {
            log.warn("Could not index incident {}: {}", inc.id, e.getMessage());
        }
    }
}
