package com.wallet.dto.response;

import com.wallet.entity.Currency;
import com.wallet.entity.TransactionType;

import java.math.BigDecimal;

public record CategorySummaryResponse(
        Long categoryId,
        String categoryName,
        TransactionType transactionType,
        Currency currency,
        BigDecimal totalAmount,
        Long transactionCount) {
}