package com.Minh.backend.service.impl;

import com.Minh.backend.dto.response.HealthCheckResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class HealthCheckServiceImplTest {

    private HealthCheckServiceImpl healthCheckService;

    @BeforeEach
    void setUp() {
        healthCheckService = new HealthCheckServiceImpl();
        ReflectionTestUtils.setField(healthCheckService, "serviceName", "backend");
        ReflectionTestUtils.setField(healthCheckService, "appVersion", "1.0.0");
    }

    @Test
    void checkHealth_returnsUpStatusWithConfiguredMetadata() {
        HealthCheckResponse response = healthCheckService.checkHealth();

        assertThat(response).isNotNull();
        assertThat(response.getService()).isEqualTo("backend");
        assertThat(response.getStatus()).isEqualTo("UP");
        assertThat(response.getVersion()).isEqualTo("1.0.0");
        assertThat(response.getTimestamp()).isNotNull();
    }
}
