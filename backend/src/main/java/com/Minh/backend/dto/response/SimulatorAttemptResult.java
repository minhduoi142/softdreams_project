package com.Minh.backend.dto.response;

import com.Minh.backend.entity.enums.WebhookAckStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulatorAttemptResult {

    private int attemptNumber;
    private int httpStatus;
    private String message;
    private WebhookAckStatus ackStatus;
    private boolean duplicate;
}
