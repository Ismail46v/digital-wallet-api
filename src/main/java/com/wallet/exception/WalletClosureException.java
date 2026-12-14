package com.wallet.exception;

import org.springframework.http.HttpStatus;

import java.math.BigDecimal;

/** 409: a wallet can only be closed when its balance is zero. */
public class WalletClosureException extends ApiException {

    public WalletClosureException(Long walletId, BigDecimal balance) {
        super(HttpStatus.CONFLICT,
                "Cannot close wallet %d with non-zero balance: %s".formatted(walletId, balance));
    }
}