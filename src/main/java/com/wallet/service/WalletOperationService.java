package com.wallet.service;

import com.wallet.dto.request.WalletOperationRequest;
import com.wallet.dto.response.TransactionResponse;
import com.wallet.entity.Category;
import com.wallet.entity.Tag;
import com.wallet.entity.Transaction;
import com.wallet.entity.TransactionStatus;
import com.wallet.entity.TransactionType;
import com.wallet.entity.Wallet;
import com.wallet.exception.DuplicateIdempotencyKeyException;
import com.wallet.exception.InsufficientFundsException;
import com.wallet.exception.InvalidRequestException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.exception.WalletNotActiveException;
import com.wallet.mapper.TransactionMapper;
import com.wallet.repository.CategoryRepository;
import com.wallet.repository.TagRepository;
import com.wallet.repository.TransactionRepository;
import com.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Atomic deposit and withdrawal operations with pessimistic row locking and idempotency protection.
 */
@Service
@RequiredArgsConstructor
public class WalletOperationService {

    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final CategoryRepository categoryRepository;
    private final TagRepository tagRepository;
    private final TransactionMapper transactionMapper;

    @Transactional
    public TransactionResponse deposit(Long walletId, WalletOperationRequest request, String idempotencyKey) {
        return executeOperation(walletId, request, idempotencyKey, true);
    }

    @Transactional
    public TransactionResponse withdraw(Long walletId, WalletOperationRequest request, String idempotencyKey) {
        return executeOperation(walletId, request, idempotencyKey, false);
    }

    private TransactionResponse executeOperation(Long walletId,
                                                 WalletOperationRequest request,
                                                 String idempotencyKey,
                                                 boolean isDeposit) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidRequestException("Idempotency-Key is required");
        }
        BigDecimal amount = TransactionSupport.normalizeAmount(request.amount(), InvalidRequestException::new);

        // 1. Idempotency pre-check.
        if (transactionRepository.existsByIdempotencyKey(idempotencyKey)) {
            throw new DuplicateIdempotencyKeyException(idempotencyKey);
        }

        // 2. Acquire pessimistic lock before reading balance or status.
        Wallet wallet = walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet", walletId));

        // 3. Validate active status.
        if (!wallet.isActive()) {
            throw new WalletNotActiveException(wallet.getId(), wallet.getStatus());
        }

        // 4. For withdrawals, check sufficient funds.
        if (!isDeposit && wallet.getBalance().compareTo(amount) < 0) {
            throw new InsufficientFundsException(wallet.getId());
        }

        // 5. Resolve optional relations.
        Category category = TransactionSupport.resolveCategory(categoryRepository, request.categoryId());
        Set<Tag> tags = TransactionSupport.resolveTags(tagRepository, request.tagIds(), InvalidRequestException::new);

        // 6. Update balance and build transaction matching chk_transactions_wallets_by_type.
        Transaction transaction = new Transaction();
        if (isDeposit) {
            wallet.setBalance(wallet.getBalance().add(amount));
            transaction.setSourceWallet(null);
            transaction.setTargetWallet(wallet);
            transaction.setType(TransactionType.DEPOSIT);
        } else {
            wallet.setBalance(wallet.getBalance().subtract(amount));
            transaction.setSourceWallet(wallet);
            transaction.setTargetWallet(null);
            transaction.setType(TransactionType.WITHDRAWAL);
        }

        transaction.setCategory(category);
        transaction.setTags(tags);
        transaction.setAmount(amount);
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey(idempotencyKey);
        transaction.setDescription(request.description());

        // 7. Flush immediately to catch concurrent duplicate idempotency keys as 409.
        Transaction saved = TransactionSupport.saveAndFlush(transactionRepository, transaction, idempotencyKey);
        return transactionMapper.toResponse(saved);
    }
}
