package com.wallet.dto.request;

import com.wallet.entity.Currency;
import jakarta.validation.constraints.NotNull;

public record WalletCreateRequest(
        @NotNull
        Long userId,

        @NotNull
        Currency currency) {
}