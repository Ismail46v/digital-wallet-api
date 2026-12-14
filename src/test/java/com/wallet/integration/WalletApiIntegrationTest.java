package com.wallet.integration;

import com.wallet.dto.request.WalletCreateRequest;
import com.wallet.dto.request.WalletOperationRequest;
import com.wallet.dto.request.WalletStatusUpdateRequest;
import com.wallet.entity.Category;
import com.wallet.entity.CategoryType;
import com.wallet.entity.Currency;
import com.wallet.entity.Tag;
import com.wallet.entity.User;
import com.wallet.entity.WalletStatus;
import com.wallet.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.util.Set;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WalletApiIntegrationTest extends AbstractIntegrationTest {

    @Test
    void fullWalletLifecycleDepositWithdrawAndStatusTransitions() throws Exception {
        User user = createUser("Erdjan", "erdjan@wallet.bg");
        Category incomeCat = createCategory("Salary", CategoryType.INCOME);
        Tag tag = createTag("work");

        // 1. Create wallet -> 201
        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new WalletCreateRequest(user.getId(), Currency.BGN))))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/wallets/1")))
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // 2. List user wallets -> 200
        mockMvc.perform(get("/api/v1/users/" + user.getId() + "/wallets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        // 3. Deposit 100.0000 -> 201
        WalletOperationRequest depositReq = new WalletOperationRequest(
                new BigDecimal("100.0000"), incomeCat.getId(), Set.of(tag.getId()), "Initial deposit");
        mockMvc.perform(post("/api/v1/wallets/1/deposit")
                        .header("Idempotency-Key", "dep-api-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(depositReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.sourceWalletId").value(nullValue()))
                .andExpect(jsonPath("$.targetWalletId").value(1))
                .andExpect(jsonPath("$.currency").value("BGN"))
                .andExpect(jsonPath("$.categoryName").value("Salary"))
                .andExpect(jsonPath("$.tags[0].name").value("work"));

        // 4. Duplicate Idempotency-Key -> 409
        mockMvc.perform(post("/api/v1/wallets/1/deposit")
                        .header("Idempotency-Key", "dep-api-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(depositReq)))
                .andExpect(status().isConflict());

        // 5. Missing Idempotency-Key -> 400
        mockMvc.perform(post("/api/v1/wallets/1/deposit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(depositReq)))
                .andExpect(status().isBadRequest());

        // 6. Attempt to close wallet with positive balance -> 409
        mockMvc.perform(patch("/api/v1/wallets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new WalletStatusUpdateRequest(WalletStatus.CLOSED))))
                .andExpect(status().isConflict());

        // 7. Withdraw more than balance -> 422
        WalletOperationRequest tooMuch = new WalletOperationRequest(new BigDecimal("150.0000"), null, null, null);
        mockMvc.perform(post("/api/v1/wallets/1/withdraw")
                        .header("Idempotency-Key", "wd-too-much")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tooMuch)))
                .andExpect(status().isUnprocessableEntity());

        // 8. Withdraw remaining 100.0000 -> 201
        WalletOperationRequest withdrawAll = new WalletOperationRequest(new BigDecimal("100.0000"), null, null, "Empty");
        mockMvc.perform(post("/api/v1/wallets/1/withdraw")
                        .header("Idempotency-Key", "wd-all")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(withdrawAll)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("WITHDRAWAL"))
                .andExpect(jsonPath("$.sourceWalletId").value(1))
                .andExpect(jsonPath("$.targetWalletId").value(nullValue()));

        // 9. Freeze -> Active -> Close (balance is 0) -> Reopen fails (409)
        mockMvc.perform(patch("/api/v1/wallets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new WalletStatusUpdateRequest(WalletStatus.FROZEN))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FROZEN"));

        mockMvc.perform(patch("/api/v1/wallets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new WalletStatusUpdateRequest(WalletStatus.ACTIVE))))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/wallets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new WalletStatusUpdateRequest(WalletStatus.CLOSED))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        mockMvc.perform(patch("/api/v1/wallets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new WalletStatusUpdateRequest(WalletStatus.ACTIVE))))
                .andExpect(status().isConflict());
    }
}