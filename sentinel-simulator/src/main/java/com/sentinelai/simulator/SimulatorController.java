package com.sentinelai.simulator;

import com.sentinelai.common.ActionType;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/simulate")
public class SimulatorController {

    public record FaultRequest(String service, FaultType type) {}
    public record RemediationRequest(String service, ActionType action) {}

    private final SimulationEngine engine;

    public SimulatorController(SimulationEngine engine) {
        this.engine = engine;
    }

    @GetMapping("/scenarios")
    public Map<String, String> scenarios() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Scenario s : Scenario.values()) out.put(s.name(), s.description());
        return out;
    }

    @PostMapping("/scenarios/{name}")
    public Map<String, Object> run(@PathVariable Scenario name) {
        engine.run(name);
        return Map.of("started", name.name(), "description", name.description());
    }

    @PostMapping("/faults")
    public ResponseEntity<Map<String, String>> inject(@RequestBody FaultRequest req) {
        engine.inject(req.service(), req.type());
        return ResponseEntity.ok(Map.of("injected", req.type() + "@" + req.service()));
    }

    @PostMapping("/reset")
    public Map<String, String> reset() {
        engine.reset();
        return Map.of("status", "all faults cleared");
    }

    @PostMapping("/remediate")
    public RemediationResult remediate(@RequestBody RemediationRequest req) {
        return engine.remediate(req.service(), req.action());
    }

    @GetMapping("/state")
    public Map<String, Object> state() {
        return engine.snapshot();
    }
}
