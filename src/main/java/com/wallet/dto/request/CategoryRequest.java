package com.wallet.dto.request;

import com.wallet.entity.CategoryType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The name is normalized by the service ({@code trim()}). */
public record CategoryRequest(
        @NotBlank
        @Size(max = 80)
        String name,

        @NotNull
        CategoryType type) {
}