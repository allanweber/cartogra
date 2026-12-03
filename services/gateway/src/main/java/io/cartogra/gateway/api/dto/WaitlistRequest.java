package io.cartogra.gateway.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WaitlistRequest(
    @NotBlank @Email @Size(max = 320) String email
) {}
