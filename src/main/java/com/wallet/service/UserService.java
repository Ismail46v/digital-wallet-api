package com.wallet.service;

import com.wallet.dto.request.UserRequest;
import com.wallet.dto.response.PageResponse;
import com.wallet.dto.response.UserResponse;
import com.wallet.entity.User;
import com.wallet.exception.DuplicateResourceException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.exception.UserHasWalletsException;
import com.wallet.mapper.UserMapper;
import com.wallet.repository.UserRepository;
import com.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final UserMapper userMapper;

    @Transactional
    public UserResponse create(UserRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw duplicate(email, null);
        }
        User user = new User(request.fullName().trim(), email);
        return userMapper.toResponse(saveAndFlush(user));
    }

    public PageResponse<UserResponse> findAll(Pageable pageable) {
        return PageResponse.from(userRepository.findAll(pageable).map(userMapper::toResponse));
    }

    public UserResponse findById(Long id) {
        return userMapper.toResponse(getUser(id));
    }

    @Transactional
    public UserResponse update(Long id, UserRequest request) {
        User user = getUser(id);
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmailAndIdNot(email, id)) {
            throw duplicate(email, null);
        }
        user.setFullName(request.fullName().trim());
        user.setEmail(email);
        return userMapper.toResponse(saveAndFlush(user));
    }

    /** A user who still owns wallets cannot be deleted (409), so no wallet is ever left without an owner. */
    @Transactional
    public void delete(Long id) {
        User user = getUser(id);
        if (walletRepository.existsByUserId(id)) {
            throw new UserHasWalletsException(id);
        }
        userRepository.delete(user);
    }

    static String normalizeEmail(String rawEmail) {
        return rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    private User getUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
    }

    /** The pre-check is not race-free: the UNIQUE constraint on email catches concurrent duplicates. */
    private User saveAndFlush(User user) {
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw duplicate(user.getEmail(), ex);
        }
    }

    private static DuplicateResourceException duplicate(String email, Throwable cause) {
        String message = "User with email '%s' already exists".formatted(email);
        return cause == null ? new DuplicateResourceException(message) : new DuplicateResourceException(message, cause);
    }
}
