package com.wallet.controller;

import com.wallet.dto.request.WalletCreateRequest;
import com.wallet.dto.request.WalletOperationRequest;
import com.wallet.dto.request.WalletStatusUpdateRequest;
import com.wallet.dto.response.TransactionResponse;
import com.wallet.dto.response.WalletResponse;
import com.wallet.exception.ErrorResponse;
import com.wallet.service.WalletOperationService;
import com.wallet.service.WalletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@Tag(name = "Wallets", description = "Wallet lifecycle, status transitions, deposits and withdrawals")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class WalletController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final WalletService walletService;
    private final WalletOperationService walletOperationService;

    @Operation(summary = "Create a new wallet for an existing user",
            description = "Starts with balance 0.0000 and status ACTIVE.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Wallet created"),
            @ApiResponse(responseCode = "400", description = "Validation failed",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Owner user not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/wallets")
    public ResponseEntity<WalletResponse> create(@Valid @RequestBody WalletCreateRequest request) {
        WalletResponse created = walletService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "Get a wallet by id")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Wallet found"),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/wallets/{id}")
    public WalletResponse findById(@Parameter(description = "Wallet id", required = true) @PathVariable Long id) {
        return walletService.findById(id);
    }

    @Operation(summary = "List all wallets belonging to a user")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "List of user's wallets"),
            @ApiResponse(responseCode = "404", description = "User not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/users/{userId}/wallets")
    public List<WalletResponse> findByUserId(
            @Parameter(description = "User id", required = true) @PathVariable Long userId) {
        return walletService.findByUserId(userId);
    }

    @Operation(summary = "Update wallet status (ACTIVE, FROZEN, CLOSED)",
            description = "ACTIVE <-> FROZEN is allowed. Transitioning to CLOSED requires a zero balance. "
                    + "A CLOSED wallet cannot be reopened.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Wallet status updated"),
            @ApiResponse(responseCode = "400", description = "Validation failed",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Invalid status transition or non-zero balance on closure",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PatchMapping("/wallets/{id}/status")
    public WalletResponse updateStatus(
            @Parameter(description = "Wallet id", required = true) @PathVariable Long id,
            @Valid @RequestBody WalletStatusUpdateRequest request) {
        return walletService.updateStatus(id, request);
    }

    @Operation(summary = "Deposit funds into an active wallet",
            description = "Atomic operation with pessimistic row locking. Repeating an Idempotency-Key returns 409.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Deposit completed"),
            @ApiResponse(responseCode = "400", description = "Validation failed or missing Idempotency-Key",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Wallet, category or tag not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Wallet is not ACTIVE or duplicate Idempotency-Key",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/wallets/{walletId}/deposit")
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionResponse deposit(
            @Parameter(description = "Target wallet id", required = true) @PathVariable Long walletId,
            @Parameter(description = "Unique client-generated key (e.g. UUID), max 100 characters", required = true)
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody WalletOperationRequest request) {
        return walletOperationService.deposit(walletId, request, idempotencyKey);
    }

    @Operation(summary = "Withdraw funds from an active wallet",
            description = "Atomic operation with pessimistic row locking. Repeating an Idempotency-Key returns 409.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Withdrawal completed"),
            @ApiResponse(responseCode = "400", description = "Validation failed or missing Idempotency-Key",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Wallet, category or tag not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Wallet is not ACTIVE or duplicate Idempotency-Key",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "422", description = "Insufficient funds",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/wallets/{walletId}/withdraw")
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionResponse withdraw(
            @Parameter(description = "Source wallet id", required = true) @PathVariable Long walletId,
            @Parameter(description = "Unique client-generated key (e.g. UUID), max 100 characters", required = true)
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody WalletOperationRequest request) {
        return walletOperationService.withdraw(walletId, request, idempotencyKey);
    }
}