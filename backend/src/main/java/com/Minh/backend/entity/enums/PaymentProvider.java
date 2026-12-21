package com.Minh.backend.entity.enums;

import com.Minh.backend.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.Arrays;
import java.util.Locale;

public enum PaymentProvider {
    SEPAY,
    PAYOS;

    public static PaymentProvider fromString(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException("Payment provider is required", HttpStatus.BAD_REQUEST);
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(p -> p.name().equals(normalized))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "Unsupported payment provider: " + value,
                        HttpStatus.BAD_REQUEST
                ));
    }
}
