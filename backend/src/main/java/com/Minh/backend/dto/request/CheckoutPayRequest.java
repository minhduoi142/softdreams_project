package com.Minh.backend.dto.request;

import com.Minh.backend.entity.enums.PaymentProvider;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
public class CheckoutPayRequest {

    @NotNull(message = "provider is required")
    private PaymentProvider provider;

    @DecimalMin(value = "0.01", message = "amount must be greater than 0")
    private BigDecimal amount;
}
