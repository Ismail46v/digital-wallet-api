package com.wallet.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The email is normalized by the service ({@code trim().toLowerCase(Locale.ROOT)}). */
public record UserRequest(
        @NotBlank
        @Size(max = 120)
        String fullName,

        @NotBlank
        @Email
        @Size(max = 150)
        String email) {

    /** Trims before {@code @Email} runs, so " a@b.bg " is accepted; the service lower-cases it. */
    public UserRequest {
        email = email == null ? null : email.trim();
    }
}