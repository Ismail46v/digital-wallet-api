package com.wallet.dto.response;

import com.wallet.entity.CategoryType;

public record CategoryResponse(
        Long id,
        String name,
        CategoryType type) {
}