package com.wallet.integration;

import com.wallet.dto.request.WalletOperationRequest;
import com.wallet.dto.request.WalletStatusUpdateRequest;
import com.wallet.entity.Currency;
import com.wallet.entity.Wallet;
import com.wallet.entity.WalletStatus;
import com.wallet.exception.DuplicateIdempotencyKeyException;
import com.wallet.exception.InsufficientFundsException;
import com.wallet.exception.WalletClosureException;
import com.wallet.exception.WalletNotActiveException;
import com.wallet.service.WalletOperationService;
import com.wallet.service.WalletService;
import com.wallet.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class WalletConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WalletOperationService walletOperationService;

    @Autowired
    private WalletService walletService;

    @Test
    void concurrentWithdrawalsPreventDoubleSpend() throws Exception {
        Wallet wallet = createWallet(Currency.BGN, "100.0000");
        int threads = 5;
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Throwable>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int index = i;
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    startLatch.await(5, TimeUnit.SECONDS);
                    try {
                        walletOperationService.withdraw(
                                wallet.getId(),
                                new WalletOperationRequest(new BigDecimal("30.0000"), null, null, "Withdraw #" + index),
                                "concurrent-wd-" + index);
                        return null;
                    } catch (Throwable t) {
                        return t;
                    }
                }));
            }

            assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
            startLatch.countDown();

            int successCount = 0;
            int insufficientCount = 0;
            for (Future<Throwable> future : futures) {
                Throwable error = future.get(10, TimeUnit.SECONDS);
                if (error == null) {
                    successCount++;
                } else if (error instanceof InsufficientFundsException) {
                    insufficientCount++;
                } else {
                    throw new AssertionError("Unexpected exception during concurrent withdrawal", error);
                }
            }

            assertThat(successCount).isEqualTo(3);
            assertThat(insufficientCount).isEqualTo(2);
            assertThat(balanceOf(wallet)).isEqualByComparingTo("10.0000");
            assertThat(transactionRepository.count()).isEqualTo(3);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentWithdrawalsWithSameIdempotencyKeyProcessOnlyOnce() throws Exception {
        Wallet wallet = createWallet(Currency.BGN, "100.0000");
        int threads = 5;
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        String sharedKey = "shared-withdraw-key-2026";

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Throwable>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    startLatch.await(5, TimeUnit.SECONDS);
                    try {
                        walletOperationService.withdraw(
                                wallet.getId(),
                                new WalletOperationRequest(new BigDecimal("20.0000"), null, null, "Idempotent withdraw"),
                                sharedKey);
                        return null;
                    } catch (Throwable t) {
                        return t;
                    }
                }));
            }

            assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
            startLatch.countDown();

            int successCount = 0;
            int duplicateKeyCount = 0;
            for (Future<Throwable> future : futures) {
                Throwable error = future.get(10, TimeUnit.SECONDS);
                if (error == null) {
                    successCount++;
                } else if (error instanceof DuplicateIdempotencyKeyException) {
                    duplicateKeyCount++;
                } else {
                    throw new AssertionError("Unexpected exception during idempotent concurrency test", error);
                }
            }

            assertThat(successCount).isEqualTo(1);
            assertThat(duplicateKeyCount).isEqualTo(4);
            assertThat(balanceOf(wallet)).isEqualByComparingTo("80.0000");
            assertThat(transactionRepository.count()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentCloseAndDepositNeverLeavesClosedWalletWithPositiveBalance() throws Exception {
        Wallet wallet = createWallet(Currency.BGN, "0.0000");
        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startLatch = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Throwable> closeTask = () -> {
                readyLatch.countDown();
                startLatch.await(5, TimeUnit.SECONDS);
                try {
                    walletService.updateStatus(wallet.getId(), new WalletStatusUpdateRequest(WalletStatus.CLOSED));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            };

            Callable<Throwable> depositTask = () -> {
                readyLatch.countDown();
                startLatch.await(5, TimeUnit.SECONDS);
                try {
                    walletOperationService.deposit(
                            wallet.getId(),
                            new WalletOperationRequest(new BigDecimal("50.0000"), null, null, "Race deposit"),
                            "race-deposit-close");
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            };

            Future<Throwable> closeFuture = executor.submit(closeTask);
            Future<Throwable> depositFuture = executor.submit(depositTask);

            assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
            startLatch.countDown();

            Throwable closeError = closeFuture.get(10, TimeUnit.SECONDS);
            Throwable depositError = depositFuture.get(10, TimeUnit.SECONDS);

            Wallet reloaded = walletRepository.findById(wallet.getId()).orElseThrow();
            if (reloaded.getStatus() == WalletStatus.CLOSED) {
                assertThat(closeError).isNull();
                assertThat(depositError).isInstanceOf(WalletNotActiveException.class);
                assertThat(reloaded.getBalance()).isEqualByComparingTo("0.0000");
            } else {
                assertThat(reloaded.getStatus()).isEqualTo(WalletStatus.ACTIVE);
                assertThat(depositError).isNull();
                assertThat(closeError).isInstanceOf(WalletClosureException.class);
                assertThat(reloaded.getBalance()).isEqualByComparingTo("50.0000");
            }
        } catch (ExecutionException e) {
            throw new AssertionError(e);
        } finally {
            executor.shutdownNow();
        }
    }
}