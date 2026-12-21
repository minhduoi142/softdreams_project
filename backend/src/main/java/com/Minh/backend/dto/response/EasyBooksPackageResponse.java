package com.Minh.backend.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EasyBooksPackageResponse {

    private String code;
    private String name;
    private String billingCycle;
    private BigDecimal price;
    private String description;
}
