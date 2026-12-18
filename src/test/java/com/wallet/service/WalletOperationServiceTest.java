package com.wallet.service;

import com.wallet.dto.request.WalletOperationRequest;
import com.wallet.dto.response.TransactionResponse;
import com.wallet.entity.Category;
import com.wallet.entity.CategoryType;
import com.wallet.entity.Currency;
import com.wallet.entity.Tag;
import com.wallet.entity.Transaction;
import com.wallet.entity.TransactionStatus;
import com.wallet.entity.TransactionType;
import com.wallet.entity.User;
import com.wallet.entity.Wallet;
import com.wallet.entity.WalletStatus;
import com.wallet.exception.DuplicateIdempotencyKeyException;
import com.wallet.exception.InsufficientFundsException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.exception.WalletNotActiveException;
import com.wallet.mapper.TransactionMapper;
import com.wallet.repository.CategoryRepository;
import com.wallet.repository.TagRepository;
import com.wallet.repository.TransactionRepository;
import com.wallet.repository.WalletRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WalletOperationServiceTest {

    @Mock
    private WalletRepository walletRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private TagRepository tagRepository;

    @Spy
    private TransactionMapper transactionMapper = Mappers.getMapper(TransactionMapper.class);

    @InjectMocks
    private WalletOperationService walletOperationService;

    @Test
    void depositCreditsBalanceAndCreatesDepositTransaction() {
        Wallet wallet = activeWallet(1L, "50.0000");
        Category category = new Category("Salary", CategoryType.INCOME);
        category.setId(2L);
        Tag tag = new Tag("bonus");
        tag.setId(3L);

        when(transactionRepository.existsByIdempotencyKey("dep-1")).thenReturn(false);
        when(walletRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(wallet));
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(category));
        when(tagRepository.findAllById(Set.of(3L))).thenReturn(List.of(tag));
        when(transactionRepository.saveAndFlush(any(Transaction.class))).thenAnswer(invocation -> {
            Transaction tx = invocation.getArgument(0);
            tx.setId(100L);
            return tx;
        });

        WalletOperationRequest request = new WalletOperationRequest(
                new BigDecimal("25.5000"), 2L, Set.of(3L), "Monthly bonus");
        TransactionResponse response = walletOperationService.deposit(1L, request, "dep-1");

        assertThat(wallet.getBalance()).isEqualByComparingTo("75.5000");
        assertThat(response.type()).isEqualTo(TransactionType.DEPOSIT);
        assertThat(response.status()).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(response.sourceWalletId()).isNull();
        assertThat(response.targetWalletId()).isEqualTo(1L);
        assertThat(response.currency()).isEqualTo(Currency.BGN);
        assertThat(response.categoryName()).isEqualTo("Salary");
        assertThat(response.tags()).hasSize(1);
    }

    @Test
    void withdrawDebitsBalanceAndCreatesWithdrawalTransaction() {
        Wallet wallet = activeWallet(1L, "100.0000");
        when(transactionRepository.existsByIdempotencyKey("wd-1")).thenReturn(false);
        when(walletRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(wallet));
        when(transactionRepository.saveAndFlush(any(Transaction.class))).thenAnswer(invocation -> {
            Transaction tx = invocation.getArgument(0);
            tx.setId(101L);
            return tx;
        });

        WalletOperationRequest request = new WalletOperationRequest(
                new BigDecimal("40.0000"), null, null, "ATM cash");
        TransactionResponse response = walletOperationService.withdraw(1L, request, "wd-1");

        assertThat(wallet.getBalance()).isEqualByComparingTo("60.0000");
        assertThat(response.type()).isEqualTo(TransactionType.WITHDRAWAL);
        assertThat(response.sourceWalletId()).isEqualTo(1L);
        assertThat(response.targetWalletId()).isNull();
        assertThat(response.currency()).isEqualTo(Currency.BGN);
    }

    @Test
    void operationThrowsWalletNotActiveWhenWalletFrozen() {
        Wallet wallet = activeWallet(1L, "100.0000");
        wallet.setStatus(WalletStatus.FROZEN);

        when(transactionRepository.existsByIdempotencyKey("dep-frozen")).thenReturn(false);
        when(walletRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(wallet));

        WalletOperationRequest request = new WalletOperationRequest(new BigDecimal("10.0000"), null, null, null);

        assertThatThrownBy(() -> walletOperationService.deposit(1L, request, "dep-frozen"))
                .isInstanceOf(WalletNotActiveException.class);
    }

    @Test
    void withdrawThrowsInsufficientFundsWhenBalanceTooLow() {
        Wallet wallet = activeWallet(1L, "15.0000");
        when(transactionRepository.existsByIdempotencyKey("wd-low")).thenReturn(false);
        when(walletRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(wallet));

        WalletOperationRequest request = new WalletOperationRequest(new BigDecimal("20.0000"), null, null, null);

        assertThatThrownBy(() -> walletOperationService.withdraw(1L, request, "wd-low"))
                .isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void operationThrowsDuplicateIdempotencyKeyOnPreCheck() {
        when(transactionRepository.existsByIdempotencyKey("dup-key")).thenReturn(true);

        WalletOperationRequest request = new WalletOperationRequest(new BigDecimal("10.0000"), null, null, null);

        assertThatThrownBy(() -> walletOperationService.deposit(1L, request, "dup-key"))
                .isInstanceOf(DuplicateIdempotencyKeyException.class);
    }

    @Test
    void operationTranslatesUniqueConstraintViolationToDuplicateIdempotencyKey() {
        Wallet wallet = activeWallet(1L, "100.0000");
        when(transactionRepository.existsByIdempotencyKey("race-key")).thenReturn(false);
        when(walletRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(wallet));

        ConstraintViolationException hibernateCve = new ConstraintViolationException(
                "duplicate key",
                new SQLException("duplicate key", "23505"),
                TransactionSupport.IDEMPOTENCY_KEY_CONSTRAINT);
        when(transactionRepository.saveAndFlush(any(Transaction.class)))
                .thenThrow(new DataIntegrityViolationException("constraint", hibernateCve));

        WalletOperationRequest request = new WalletOperationRequest(new BigDecimal("10.0000"), null, null, null);

        assertThatThrownBy(() -> walletOperationService.deposit(1L, request, "race-key"))
                .isInstanceOf(DuplicateIdempotencyKeyException.class);
    }

    @Test
    void operationThrowsNotFoundWhenCategoryOrTagMissing() {
        Wallet wallet = activeWallet(1L, "100.0000");
        when(transactionRepository.existsByIdempotencyKey("cat-miss")).thenReturn(false);
        when(walletRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(wallet));
        when(categoryRepository.findById(999L)).thenReturn(Optional.empty());

        WalletOperationRequest missingCat = new WalletOperationRequest(new BigDecimal("10.0000"), 999L, null, null);
        assertThatThrownBy(() -> walletOperationService.deposit(1L, missingCat, "cat-miss"))
                .isInstanceOf(ResourceNotFoundException.class);

        when(transactionRepository.existsByIdempotencyKey("tag-miss")).thenReturn(false);
        Tag one = new Tag("one");
        one.setId(1L);
        when(tagRepository.findAllById(Set.of(1L, 2L))).thenReturn(List.of(one));

        WalletOperationRequest missingTag = new WalletOperationRequest(new BigDecimal("10.0000"), null, Set.of(1L, 2L), null);
        assertThatThrownBy(() -> walletOperationService.deposit(1L, missingTag, "tag-miss"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private static Wallet activeWallet(Long id, String balance) {
        User owner = new User("Erdjan", "erdjan@example.com");
        owner.setId(10L);
        Wallet wallet = new Wallet(owner, Currency.BGN, new BigDecimal(balance));
        wallet.setId(id);
        wallet.setStatus(WalletStatus.ACTIVE);
        return wallet;
    }
}