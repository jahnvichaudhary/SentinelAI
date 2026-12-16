package com.sentinelai.detector;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;
import org.junit.jupiter.api.Test;

class EwmaDetectorTest {

    private EwmaDetector warmedUp(Random rnd) {
        EwmaDetector d = new EwmaDetector(0.05, 3.5, 30, 3);
        for (int i = 0; i < 100; i++) {
            assertThat(d.observe(100 + rnd.nextGaussian() * 5).anomaly()).isFalse();
        }
        return d;
    }

    @Test
    void normalNoiseNeverFires() {
        Random rnd = new Random(42);
        EwmaDetector d = warmedUp(rnd);
        for (int i = 0; i < 500; i++) {
            assertThat(d.observe(100 + rnd.nextGaussian() * 5).anomaly()).isFalse();
        }
    }

    @Test
    void sustainedSpikeFiresOnThirdConsecutiveBreach() {
        EwmaDetector d = warmedUp(new Random(1));
        assertThat(d.observe(900).anomaly()).isFalse();
        assertThat(d.observe(900).anomaly()).isFalse();
        EwmaDetector.Result r = d.observe(900);
        assertThat(r.anomaly()).isTrue();
        assertThat(r.zScore()).isGreaterThan(3.5);
    }

    @Test
    void singleSpikeIsIgnored() {
        EwmaDetector d = warmedUp(new Random(2));
        assertThat(d.observe(900).anomaly()).isFalse();
        assertThat(d.observe(100).anomaly()).isFalse();
        assertThat(d.observe(900).anomaly()).isFalse();
    }
}
