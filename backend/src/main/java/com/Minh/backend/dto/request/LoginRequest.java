package com.Minh.backend.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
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
public class LoginRequest {

    @Schema(description = "Operator username", example = "admin")
    @NotBlank(message = "Username is required")
    private String username;

    @Schema(description = "Operator password", example = "Admin@123")
    @NotBlank(message = "Password is required")
    private String password;
}
