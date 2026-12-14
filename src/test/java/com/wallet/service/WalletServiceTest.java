package com.wallet.service;

import com.wallet.dto.request.WalletCreateRequest;
import com.wallet.dto.request.WalletStatusUpdateRequest;
import com.wallet.dto.response.WalletResponse;
import com.wallet.entity.Currency;
import com.wallet.entity.User;
import com.wallet.entity.Wallet;
import com.wallet.entity.WalletStatus;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.exception.WalletClosureException;
import com.wallet.exception.WalletNotActiveException;
import com.wallet.mapper.WalletMapper;
import com.wallet.repository.UserRepository;
import com.wallet.repository.WalletRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WalletServiceTest {

    @Mock
    private WalletRepository walletRepository;

    @Mock
    private UserRepository userRepository;

    @Spy
    private WalletMapper walletMapper = Mappers.getMapper(WalletMapper.class);

    @InjectMocks
    private WalletService walletService;

    @Test
    void createCreatesActiveWalletWithZeroBalance() {
        User owner = new User("Erdjan", "erdjan@example.com");
        owner.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(walletRepository.saveAndFlush(any(Wallet.class))).thenAnswer(invocation -> {
            Wallet w = invocation.getArgument(0);
            w.setId(10L);
            return w;
        });

        WalletResponse response = walletService.create(new WalletCreateRequest(1L, Currency.BGN));

        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.userId()).isEqualTo(1L);
        assertThat(response.currency()).isEqualTo(Currency.BGN);
        assertThat(response.balance()).isEqualByComparingTo("0.0000");
        assertThat(response.status()).isEqualTo(WalletStatus.ACTIVE);
    }

    @Test
    void createThrowsNotFoundWhenUserDoesNotExist() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> walletService.create(new WalletCreateRequest(99L, Currency.EUR)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateStatusAllowsClosingZeroBalanceWallet() {
        User owner = new User("Erdjan", "erdjan@example.com");
        owner.setId(1L);
        Wallet wallet = new Wallet(owner, Currency.BGN, new BigDecimal("0.0000"));
        wallet.setId(10L);
        wallet.setStatus(WalletStatus.ACTIVE);

        when(walletRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(wallet));
        when(walletRepository.saveAndFlush(wallet)).thenReturn(wallet);

        WalletResponse response = walletService.updateStatus(10L, new WalletStatusUpdateRequest(WalletStatus.CLOSED));

        assertThat(response.status()).isEqualTo(WalletStatus.CLOSED);
    }

    @Test
    void updateStatusThrowsWalletClosureExceptionWhenBalanceIsPositive() {
        User owner = new User("Erdjan", "erdjan@example.com");
        owner.setId(1L);
        Wallet wallet = new Wallet(owner, Currency.BGN, new BigDecimal("25.5000"));
        wallet.setId(10L);
        wallet.setStatus(WalletStatus.ACTIVE);

        when(walletRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(wallet));

        assertThatThrownBy(() -> walletService.updateStatus(10L, new WalletStatusUpdateRequest(WalletStatus.CLOSED)))
                .isInstanceOf(WalletClosureException.class);
    }

    @Test
    void updateStatusThrowsWalletNotActiveExceptionWhenReopeningClosedWallet() {
        User owner = new User("Erdjan", "erdjan@example.com");
        owner.setId(1L);
        Wallet wallet = new Wallet(owner, Currency.BGN, BigDecimal.ZERO);
        wallet.setId(10L);
        wallet.setStatus(WalletStatus.CLOSED);

        when(walletRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(wallet));

        assertThatThrownBy(() -> walletService.updateStatus(10L, new WalletStatusUpdateRequest(WalletStatus.ACTIVE)))
                .isInstanceOf(WalletNotActiveException.class);
    }
}