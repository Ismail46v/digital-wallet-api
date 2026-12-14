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
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Atomic deposit and withdrawal operations with pessimistic row locking and idempotency protection.
 */
@Service
@RequiredArgsConstructor
public class WalletOperationService {

    static final String IDEMPOTENCY_KEY_CONSTRAINT = "uq_transactions_idempotency_key";
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";
    private static final int AMOUNT_SCALE = 4;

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
        BigDecimal amount = normalizeAmount(request.amount());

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
        Category category = resolveCategory(request.categoryId());
        Set<Tag> tags = resolveTags(request.tagIds());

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
        Transaction saved = saveAndFlush(transaction, idempotencyKey);
        return transactionMapper.toResponse(saved);
    }

    private Transaction saveAndFlush(Transaction transaction, String idempotencyKey) {
        try {
            return transactionRepository.saveAndFlush(transaction);
        } catch (DataIntegrityViolationException ex) {
            if (isIdempotencyKeyViolation(ex)) {
                throw new DuplicateIdempotencyKeyException(idempotencyKey, ex);
            }
            throw ex;
        }
    }

    static boolean isIdempotencyKeyViolation(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof ConstraintViolationException cve
                    && IDEMPOTENCY_KEY_CONSTRAINT.equalsIgnoreCase(cve.getConstraintName())) {
                return true;
            }
            if (cause instanceof SQLException sql
                    && UNIQUE_VIOLATION_SQL_STATE.equals(sql.getSQLState())
                    && sql.getMessage() != null
                    && sql.getMessage().contains(IDEMPOTENCY_KEY_CONSTRAINT)) {
                return true;
            }
        }
        return false;
    }

    private static BigDecimal normalizeAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidRequestException("Amount must be greater than zero");
        }
        if (amount.stripTrailingZeros().scale() > AMOUNT_SCALE) {
            throw new InvalidRequestException("Amount must have at most %d decimal places".formatted(AMOUNT_SCALE));
        }
        return amount.setScale(AMOUNT_SCALE);
    }

    private Category resolveCategory(Long categoryId) {
        if (categoryId == null) {
            return null;
        }
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category", categoryId));
    }

    private Set<Tag> resolveTags(Set<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return new HashSet<>();
        }
        if (tagIds.stream().anyMatch(Objects::isNull)) {
            throw new InvalidRequestException("tagIds must not contain null");
        }
        List<Tag> found = tagRepository.findAllById(tagIds);
        if (found.size() < tagIds.size()) {
            Set<Long> missing = new TreeSet<>(tagIds);
            found.forEach(tag -> missing.remove(tag.getId()));
            throw new ResourceNotFoundException("Tag(s) not found: " + missing);
        }
        return new HashSet<>(found);
    }
}