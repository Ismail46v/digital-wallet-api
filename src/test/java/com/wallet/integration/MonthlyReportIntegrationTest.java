package com.wallet.integration;

import com.wallet.dto.request.TransferRequest;
import com.wallet.dto.request.WalletOperationRequest;
import com.wallet.dto.response.TransactionResponse;
import com.wallet.entity.Category;
import com.wallet.entity.CategoryType;
import com.wallet.entity.Currency;
import com.wallet.entity.User;
import com.wallet.entity.Wallet;
import com.wallet.entity.WalletStatus;
import com.wallet.service.TransferService;
import com.wallet.service.WalletOperationService;
import com.wallet.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MonthlyReportIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WalletOperationService walletOperationService;

    @Autowired
    private TransferService transferService;

    @Test
    void monthlyReportAggregatesByCurrencyTypeAndCategoryWithinSelectedUtcMonth() throws Exception {
        User user = createUser("Erdjan", "erdjan@wallet.bg");
        User otherUser = createUser("Ismail", "ismail@wallet.bg");

        Wallet bgnPrimary = createWallet(user, Currency.BGN, "0.0000", WalletStatus.ACTIVE);
        Wallet bgnSavings = createWallet(user, Currency.BGN, "0.0000", WalletStatus.ACTIVE);
        Wallet eurWallet = createWallet(user, Currency.EUR, "0.0000", WalletStatus.ACTIVE);
        Wallet otherUserBgn = createWallet(otherUser, Currency.BGN, "500.0000", WalletStatus.ACTIVE);

        Category salary = createCategory("Salary", CategoryType.INCOME);
        Category food = createCategory("Food", CategoryType.EXPENSE);

        Instant nov10 = Instant.parse("2026-11-10T12:00:00Z");
        Instant nov20 = Instant.parse("2026-11-20T18:30:00Z");
        Instant oct15 = Instant.parse("2026-10-15T09:00:00Z");

        // November BGN deposits: 1000 (Salary) + 200 (uncategorized)
        TransactionResponse depNov1 = walletOperationService.deposit(
                bgnPrimary.getId(),
                new WalletOperationRequest(new BigDecimal("1000.0000"), salary.getId(), null, "Nov salary"),
                "rep-dep-1");
        setCreatedAt(depNov1.id(), nov10);

        TransactionResponse depNov2 = walletOperationService.deposit(
                bgnPrimary.getId(),
                new WalletOperationRequest(new BigDecimal("200.0000"), null, null, "Gift"),
                "rep-dep-2");
        setCreatedAt(depNov2.id(), nov20);

        // November BGN withdrawals in Food: 30 + 20 = 50 (count 2)
        TransactionResponse wdNov1 = walletOperationService.withdraw(
                bgnPrimary.getId(),
                new WalletOperationRequest(new BigDecimal("30.0000"), food.getId(), null, "Lunch"),
                "rep-wd-1");
        setCreatedAt(wdNov1.id(), nov10);

        TransactionResponse wdNov2 = walletOperationService.withdraw(
                bgnPrimary.getId(),
                new WalletOperationRequest(new BigDecimal("20.0000"), food.getId(), null, "Dinner"),
                "rep-wd-2");
        setCreatedAt(wdNov2.id(), nov20);

        // November BGN transfer between user's wallets: 150 (uncategorized)
        TransactionResponse trNov = transferService.transfer(
                new TransferRequest(bgnPrimary.getId(), bgnSavings.getId(), new BigDecimal("150.0000"),
                        null, null, "To savings"),
                "rep-tr-1");
        setCreatedAt(trNov.id(), nov20);

        // November EUR deposit: 300 (Salary) — must stay separate from BGN!
        TransactionResponse eurDepNov = walletOperationService.deposit(
                eurWallet.getId(),
                new WalletOperationRequest(new BigDecimal("300.0000"), salary.getId(), null, "EUR freelance"),
                "rep-eur-1");
        setCreatedAt(eurDepNov.id(), nov10);

        // October BGN deposit: 999 (Salary) — outside November, must be excluded!
        TransactionResponse octDep = walletOperationService.deposit(
                bgnPrimary.getId(),
                new WalletOperationRequest(new BigDecimal("999.0000"), salary.getId(), null, "Oct salary"),
                "rep-oct-1");
        setCreatedAt(octDep.id(), oct15);

        // Other user's November BGN withdrawal: 100 — must be excluded!
        TransactionResponse otherWd = walletOperationService.withdraw(
                otherUserBgn.getId(),
                new WalletOperationRequest(new BigDecimal("100.0000"), food.getId(), null, "Other user"),
                "rep-other-1");
        setCreatedAt(otherWd.id(), nov10);

        // Query November 2026 report
        // Expected order: currency ASC (BGN, EUR), type ASC (DEPOSIT, WITHDRAWAL, TRANSFER), SUM(amount) DESC
        mockMvc.perform(get("/api/v1/users/" + user.getId() + "/reports/monthly")
                        .param("year", "2026")
                        .param("month", "11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(user.getId()))
                .andExpect(jsonPath("$.year").value(2026))
                .andExpect(jsonPath("$.month").value(11))
                .andExpect(jsonPath("$.breakdown", hasSize(5)))
                // 0: BGN | DEPOSIT | Salary | 1000.0000 | 1
                .andExpect(jsonPath("$.breakdown[0].currency").value("BGN"))
                .andExpect(jsonPath("$.breakdown[0].transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.breakdown[0].categoryName").value("Salary"))
                .andExpect(jsonPath("$.breakdown[0].totalAmount").value(1000.0))
                .andExpect(jsonPath("$.breakdown[0].transactionCount").value(1))
                // 1: BGN | DEPOSIT | null | 200.0000 | 1
                .andExpect(jsonPath("$.breakdown[1].currency").value("BGN"))
                .andExpect(jsonPath("$.breakdown[1].transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.breakdown[1].categoryId").value(nullValue()))
                .andExpect(jsonPath("$.breakdown[1].totalAmount").value(200.0))
                .andExpect(jsonPath("$.breakdown[1].transactionCount").value(1))
                // 2: BGN | WITHDRAWAL | Food | 50.0000 | 2
                .andExpect(jsonPath("$.breakdown[2].currency").value("BGN"))
                .andExpect(jsonPath("$.breakdown[2].transactionType").value("WITHDRAWAL"))
                .andExpect(jsonPath("$.breakdown[2].categoryName").value("Food"))
                .andExpect(jsonPath("$.breakdown[2].totalAmount").value(50.0))
                .andExpect(jsonPath("$.breakdown[2].transactionCount").value(2))
                // 3: BGN | TRANSFER | null | 150.0000 | 1
                .andExpect(jsonPath("$.breakdown[3].currency").value("BGN"))
                .andExpect(jsonPath("$.breakdown[3].transactionType").value("TRANSFER"))
                .andExpect(jsonPath("$.breakdown[3].totalAmount").value(150.0))
                .andExpect(jsonPath("$.breakdown[3].transactionCount").value(1))
                // 4: EUR | DEPOSIT | Salary | 300.0000 | 1
                .andExpect(jsonPath("$.breakdown[4].currency").value("EUR"))
                .andExpect(jsonPath("$.breakdown[4].transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.breakdown[4].categoryName").value("Salary"))
                .andExpect(jsonPath("$.breakdown[4].totalAmount").value(300.0))
                .andExpect(jsonPath("$.breakdown[4].transactionCount").value(1));
    }

    @Test
    void returns404ForUnknownUserAnd400ForInvalidParams() throws Exception {
        mockMvc.perform(get("/api/v1/users/9999/reports/monthly")
                        .param("year", "2026")
                        .param("month", "11"))
                .andExpect(status().isNotFound());

        User user = createUser();
        mockMvc.perform(get("/api/v1/users/" + user.getId() + "/reports/monthly")
                        .param("year", "2026")
                        .param("month", "13"))
                .andExpect(status().isBadRequest());
    }

    private void setCreatedAt(Long transactionId, Instant instant) {
        jdbcTemplate.update("UPDATE transactions SET created_at = ? WHERE id = ?",
                Timestamp.from(instant), transactionId);
    }
}