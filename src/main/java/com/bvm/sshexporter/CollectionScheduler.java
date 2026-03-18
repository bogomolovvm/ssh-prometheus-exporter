package com.bvm.sshexporter;

import com.jcraft.jsch.JSchException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;

@Service
public class CollectionScheduler {
    private final DeviceMetricsRegistry deviceMetricsRegistry;

    public CollectionScheduler(DeviceMetricsRegistry deviceMetricsRegistry) {
        this.deviceMetricsRegistry = deviceMetricsRegistry;
    }

    @Scheduled(fixedDelay = 1000)
    public void updateStat() {
        var executor = new SshCommandExecutor();

        try {
            var command = executor.execute("localhost", 2222, "testuser", "testpassword", "uptime");
            System.out.println(command);
            deviceMetricsRegistry.incrementStat();
        } catch (JSchException e) {
            throw new RuntimeException(e);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

    }
}
