package com.wallet.exception;

import org.springframework.http.HttpStatus;

/** 409: the category is referenced by one or more transactions and cannot be deleted. */
public class CategoryInUseException extends ApiException {

    public CategoryInUseException(Long categoryId) {
        super(HttpStatus.CONFLICT,
                "Cannot delete category %d because it is used by existing transactions".formatted(categoryId));
    }
}