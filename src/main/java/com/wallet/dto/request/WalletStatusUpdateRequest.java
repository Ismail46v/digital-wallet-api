package com.wallet.dto.request;

import com.wallet.entity.WalletStatus;
import jakarta.validation.constraints.NotNull;

public record WalletStatusUpdateRequest(
        @NotNull
        WalletStatus status) {
}