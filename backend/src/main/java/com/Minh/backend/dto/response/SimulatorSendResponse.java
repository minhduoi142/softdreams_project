package com.Minh.backend.dto.response;

import com.Minh.backend.entity.enums.PaymentProvider;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulatorSendResponse {

    private PaymentProvider provider;
    private String eventId;
    private String generatedTimestamp;
    private String generatedSignature;
    private List<SimulatorAttemptResult> attempts;
}
