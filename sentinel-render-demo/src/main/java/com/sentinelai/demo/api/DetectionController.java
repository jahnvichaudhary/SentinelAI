package com.sentinelai.demo.api;

import com.sentinelai.demo.detector.MetricDetectionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/demo")
public class DetectionController {

    private final MetricDetectionService detectionService;

    public DetectionController(MetricDetectionService detectionService) {
        this.detectionService = detectionService;
    }

    @PostMapping("/metrics")
    public MetricDetectionService.DetectionResult submit(
            @Valid @RequestBody MetricRequest request) {
        return detectionService.observe(
                request.service(), request.metric(), request.value());
    }

    public record MetricRequest(
            @NotBlank
            @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}")
            String service,

            @NotBlank
            @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}")
            String metric,

            @NotNull
            @DecimalMin("-1000000.0")
            @DecimalMax("1000000.0")
            Double value) {}
}