package com.Minh.backend.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CreatePackageOrderRequest {

    @NotBlank(message = "packageCode must not be blank")
    private String packageCode;

    @Size(max = 150, message = "customerName must not exceed 150 characters")
    private String customerName;
}
