package com.wallet.service;

import com.wallet.dto.request.WalletCreateRequest;
import com.wallet.dto.request.WalletStatusUpdateRequest;
import com.wallet.dto.response.WalletResponse;
import com.wallet.entity.User;
import com.wallet.entity.Wallet;
import com.wallet.entity.WalletStatus;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.exception.WalletClosureException;
import com.wallet.exception.WalletNotActiveException;
import com.wallet.mapper.WalletMapper;
import com.wallet.repository.UserRepository;
import com.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WalletService {

    private final WalletRepository walletRepository;
    private final UserRepository userRepository;
    private final WalletMapper walletMapper;

    @Transactional
    public WalletResponse create(WalletCreateRequest request) {
        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new ResourceNotFoundException("User", request.userId()));
        Wallet wallet = new Wallet(user, request.currency(), new BigDecimal("0.0000"));
        wallet.setStatus(WalletStatus.ACTIVE);
        return walletMapper.toResponse(walletRepository.saveAndFlush(wallet));
    }

    public WalletResponse findById(Long id) {
        Wallet wallet = walletRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet", id));
        return walletMapper.toResponse(wallet);
    }

    public List<WalletResponse> findByUserId(Long userId) {
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException("User", userId);
        }
        return walletMapper.toResponses(walletRepository.findAllByUserIdOrderByIdAsc(userId));
    }

    @Transactional
    public WalletResponse updateStatus(Long id, WalletStatusUpdateRequest request) {
        // Lock the wallet row first so no concurrent deposit/transfer can alter its balance during closure.
        Wallet wallet = walletRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet", id));

        WalletStatus current = wallet.getStatus();
        WalletStatus target = request.status();

        if (current == WalletStatus.CLOSED && target != WalletStatus.CLOSED) {
            throw new WalletNotActiveException(id, current);
        }

        if (target == WalletStatus.CLOSED && wallet.getBalance().compareTo(BigDecimal.ZERO) != 0) {
            throw new WalletClosureException(id, wallet.getBalance());
        }

        wallet.setStatus(target);
        return walletMapper.toResponse(walletRepository.saveAndFlush(wallet));
    }
}