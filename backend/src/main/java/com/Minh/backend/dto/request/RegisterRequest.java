package com.Minh.backend.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class RegisterRequest {

    @NotBlank(message = "username must not be blank")
    @Size(min = 3, max = 64, message = "username must be between 3 and 64 characters")
    @Pattern(
            regexp = "^[a-zA-Z0-9_.-]+$",
            message = "username may only contain letters, digits, '.', '_' and '-'"
    )
    private String username;

    @NotBlank(message = "password must not be blank")
    @Size(min = 6, max = 100, message = "password must be at least 6 characters")
    private String password;

    @NotBlank(message = "fullName must not be blank")
    @Size(min = 2, max = 120, message = "fullName must be between 2 and 120 characters")
    private String fullName;
}
