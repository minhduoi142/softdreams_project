package com.Minh.backend.service.impl;

import com.Minh.backend.dto.response.HealthCheckResponse;
import com.Minh.backend.service.HealthCheckService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class HealthCheckServiceImpl implements HealthCheckService {

    @Value("${spring.application.name:backend}")
    private String serviceName;

    @Value("${app.version:1.0.0}")
    private String appVersion;

    @Override
    public HealthCheckResponse checkHealth() {
        return HealthCheckResponse.builder()
                .service(serviceName)
                .status("UP")
                .version(appVersion)
                .timestamp(Instant.now())
                .build();
    }
}
