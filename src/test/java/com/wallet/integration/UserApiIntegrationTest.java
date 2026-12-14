package com.wallet.integration;

import com.wallet.dto.request.UserRequest;
import com.wallet.entity.Currency;
import com.wallet.entity.User;
import com.wallet.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserApiIntegrationTest extends AbstractIntegrationTest {

    @Test
    void crudLifecycleAndBusinessConstraints() throws Exception {
        UserRequest createReq = new UserRequest("Erdjan Petrov", "  ERDJAN@Wallet.BG ");

        // 201 Created + Location
        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/users/1")))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.fullName").value("Erdjan Petrov"))
                .andExpect(jsonPath("$.email").value("erdjan@wallet.bg"));

        // 409 Duplicate email (case-insensitive normalization)
        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UserRequest("Other", "erdjan@wallet.bg"))))
                .andExpect(status().isConflict());

        // 200 GET list & by id
        mockMvc.perform(get("/api/v1/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/v1/users/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("erdjan@wallet.bg"));

        // 200 PUT update
        mockMvc.perform(put("/api/v1/users/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UserRequest("Erdjan Updated", "new@wallet.bg"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Erdjan Updated"))
                .andExpect(jsonPath("$.email").value("new@wallet.bg"));

        // 204 DELETE
        mockMvc.perform(delete("/api/v1/users/1"))
                .andExpect(status().isNoContent());

        // 404 after delete
        mockMvc.perform(get("/api/v1/users/1"))
                .andExpect(status().isNotFound());
    }

    @Test
    void validationAndDeleteWithWalletsReturnExpectedErrorCodes() throws Exception {
        // 400 Bad Request
        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UserRequest("", "not-an-email"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.fullName").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists());

        // 409 Conflict when deleting user who owns a wallet
        User user = createUser("Owner", "owner@wallet.bg");
        createWallet(user, Currency.BGN, "0.0000", com.wallet.entity.WalletStatus.ACTIVE);

        mockMvc.perform(delete("/api/v1/users/" + user.getId()))
                .andExpect(status().isConflict());
    }
}