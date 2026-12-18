package com.wallet.service;

import com.wallet.entity.Category;
import com.wallet.entity.Tag;
import com.wallet.entity.Transaction;
import com.wallet.exception.ApiException;
import com.wallet.exception.DuplicateIdempotencyKeyException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.repository.CategoryRepository;
import com.wallet.repository.TagRepository;
import com.wallet.repository.TransactionRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Steps shared by every balance-changing operation ({@link TransferService}, {@link WalletOperationService}).
 * Static helpers, not a bean, so each service keeps its own repositories and its own 400 exception type
 * (passed in as {@code invalid}).
 */
final class TransactionSupport {

    /** Name of the UNIQUE constraint on {@code transactions.idempotency_key} (see V1__init_schema.sql). */
    static final String IDEMPOTENCY_KEY_CONSTRAINT = "uq_transactions_idempotency_key";
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";
    private static final int AMOUNT_SCALE = 4;

    private TransactionSupport() {
    }

    static BigDecimal normalizeAmount(BigDecimal amount, Function<String, ? extends ApiException> invalid) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw invalid.apply("Amount must be greater than zero");
        }
        if (amount.stripTrailingZeros().scale() > AMOUNT_SCALE) {
            throw invalid.apply("Amount must have at most %d decimal places".formatted(AMOUNT_SCALE));
        }
        return amount.setScale(AMOUNT_SCALE);
    }

    static Category resolveCategory(CategoryRepository categoryRepository, Long categoryId) {
        if (categoryId == null) {
            return null;
        }
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category", categoryId));
    }

    static Set<Tag> resolveTags(TagRepository tagRepository, Set<Long> tagIds,
                                Function<String, ? extends ApiException> invalid) {
        if (tagIds == null || tagIds.isEmpty()) {
            return new HashSet<>();
        }
        // Not tagIds.contains(null): immutable sets (Set.of) throw NPE on that call.
        if (tagIds.stream().anyMatch(Objects::isNull)) {
            throw invalid.apply("tagIds must not contain null");
        }
        List<Tag> found = tagRepository.findAllById(tagIds);
        if (found.size() < tagIds.size()) {
            Set<Long> missing = new TreeSet<>(tagIds);
            found.forEach(tag -> missing.remove(tag.getId()));
            throw new ResourceNotFoundException("Tag(s) not found: " + missing);
        }
        return new HashSet<>(found);
    }

    /**
     * Two requests with the same key can both pass the pre-check. The second INSERT then violates
     * {@value #IDEMPOTENCY_KEY_CONSTRAINT}. PostgreSQL makes it wait until the first transaction commits,
     * then raises 23505. {@code saveAndFlush} forces that error to happen here rather than at commit time, so it
     * can be translated into {@link DuplicateIdempotencyKeyException} (409). Throwing still rolls back the whole
     * transaction, including the balance changes. Other integrity errors are re-thrown unchanged.
     */
    static Transaction saveAndFlush(TransactionRepository transactionRepository, Transaction transaction,
                                    String idempotencyKey) {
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
}
