package com.wallet.exception;

import org.springframework.http.HttpStatus;

/** 409: the user still owns one or more wallets and cannot be deleted. */
public class UserHasWalletsException extends ApiException {

    public UserHasWalletsException(Long userId) {
        super(HttpStatus.CONFLICT, "Cannot delete user %d because they still have wallets".formatted(userId));
    }
}