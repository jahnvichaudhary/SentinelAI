package com.sentinelai.demo.detector;

/**
 * Streaming anomaly detector: exponentially weighted moving mean/variance with a z-score test.
 * <ul>
 *   <li>Only upward deviations count (latency, errors, CPU and memory are "higher is worse").</li>
 *   <li>The baseline is frozen while a breach is in progress so an incident does not poison it.</li>
 *   <li>The standard deviation has a floor (10% of the mean) so quiet metrics do not cause false alarms.</li>
 *   <li>An anomaly fires only after N consecutive breaches, which filters single-sample spikes.</li>
 * </ul>
 */
public class EwmaDetector {

    public record Result(boolean anomaly, double zScore, double expected) {}

    private final double alpha;
    private final double zThreshold;
    private final int warmup;
    private final int consecutiveRequired;

    private double mean;
    private double variance;
    private long count;
    private int breaches;

    public EwmaDetector(double alpha, double zThreshold, int warmup, int consecutiveRequired) {
        this.alpha = alpha;
        this.zThreshold = zThreshold;
        this.warmup = warmup;
        this.consecutiveRequired = consecutiveRequired;
    }

    public synchronized Result observe(double x) {
        if (count == 0) {
            mean = x;
            count = 1;
            return new Result(false, 0, mean);
        }
        double std = Math.max(Math.sqrt(variance), Math.max(Math.abs(mean) * 0.10, 0.01));
        double z = (x - mean) / std;
        boolean breach = count >= warmup && z > zThreshold;
        if (breach) {
            breaches++;
        } else {
            breaches = 0;
            double diff = x - mean;
            double incr = alpha * diff;
            mean += incr;
            variance = (1 - alpha) * (variance + diff * incr);
        }
        count++;
        return new Result(breach && breaches >= consecutiveRequired, z, mean);
    }
}

