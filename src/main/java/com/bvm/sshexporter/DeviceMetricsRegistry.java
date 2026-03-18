package com.bvm.sshexporter;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class DeviceMetricsRegistry {
    private final Counter DeviceMetricCounter;

    public DeviceMetricsRegistry(MeterRegistry registry) {
        DeviceMetricCounter = Counter.builder("device_uptime_stat")
                .description("Description of custom metric")
                .tags("environment", "development")
                .register(registry);;
    }

    public void incrementStat() {
        DeviceMetricCounter.increment();
    }
}
