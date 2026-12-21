package com.Minh.backend.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthCheckResponse {

    private String service;
    private String status;
    private String version;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant timestamp;
}
