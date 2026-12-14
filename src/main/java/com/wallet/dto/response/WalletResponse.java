package com.wallet.dto.response;

import com.wallet.entity.Currency;
import com.wallet.entity.WalletStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record WalletResponse(
        Long id,
        Long userId,
        Currency currency,
        BigDecimal balance,
        WalletStatus status,
        Instant createdAt) {
}