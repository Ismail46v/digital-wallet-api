package com.wallet.integration;

import com.wallet.dto.request.CategoryRequest;
import com.wallet.dto.request.WalletOperationRequest;
import com.wallet.entity.Category;
import com.wallet.entity.CategoryType;
import com.wallet.entity.Currency;
import com.wallet.entity.Wallet;
import com.wallet.service.WalletOperationService;
import com.wallet.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CategoryApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WalletOperationService walletOperationService;

    @Test
    void crudAndFilterByType() throws Exception {
        // 201 Created
        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CategoryRequest("Salary", CategoryType.INCOME))))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/categories/1")))
                .andExpect(jsonPath("$.name").value("Salary"));

        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CategoryRequest("Groceries", CategoryType.EXPENSE))))
                .andExpect(status().isCreated());

        // 409 Duplicate name
        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CategoryRequest("salary", CategoryType.INCOME))))
                .andExpect(status().isConflict());

        // 200 GET all & filtered
        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(get("/api/v1/categories").param("type", "EXPENSE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Groceries"));

        // 200 PUT & 204 DELETE
        mockMvc.perform(put("/api/v1/categories/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CategoryRequest("Supermarket", CategoryType.EXPENSE))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Supermarket"));

        mockMvc.perform(delete("/api/v1/categories/2"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/categories/2"))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletingCategoryUsedByTransactionReturns409AndInvalidBodyReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CategoryRequest("", null))))
                .andExpect(status().isBadRequest());

        Category used = createCategory("Utilities", CategoryType.EXPENSE);
        Wallet wallet = createWallet(Currency.BGN, "100.0000");
        walletOperationService.withdraw(
                wallet.getId(),
                new WalletOperationRequest(new BigDecimal("10.0000"), used.getId(), null, "Bill"),
                "cat-used-key");

        mockMvc.perform(delete("/api/v1/categories/" + used.getId()))
                .andExpect(status().isConflict());
    }
}