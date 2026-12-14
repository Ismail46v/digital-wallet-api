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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private WalletRepository walletRepository;

    @Spy
    private UserMapper userMapper = Mappers.getMapper(UserMapper.class);

    @InjectMocks
    private UserService userService;

    @Test
    void createNormalizesEmailAndSavesUser() {
        UserRequest request = new UserRequest("  Erdjan Ivanov  ", "  ERDJAN@Example.COM ");
        when(userRepository.existsByEmail("erdjan@example.com")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(1L);
            saved.setCreatedAt(Instant.parse("2026-11-10T10:00:00Z"));
            return saved;
        });

        UserResponse response = userService.create(request);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.fullName()).isEqualTo("Erdjan Ivanov");
        assertThat(response.email()).isEqualTo("erdjan@example.com");
    }

    @Test
    void createThrowsDuplicateResourceWhenEmailExists() {
        when(userRepository.existsByEmail("erdjan@example.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.create(new UserRequest("Erdjan", "ERDJAN@example.com")))
                .isInstanceOf(DuplicateResourceException.class);

        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void createThrowsDuplicateResourceOnConcurrentUniqueViolation() {
        when(userRepository.existsByEmail("erdjan@example.com")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("uq_users_email"));

        assertThatThrownBy(() -> userService.create(new UserRequest("Erdjan", "erdjan@example.com")))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void findAllReturnsPagedUsers() {
        User user = new User("Erdjan", "erdjan@example.com");
        user.setId(5L);
        PageRequest pageable = PageRequest.of(0, 10);
        when(userRepository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(user), pageable, 1));

        PageResponse<UserResponse> page = userService.findAll(pageable);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.content()).hasSize(1);
        assertThat(page.content().getFirst().email()).isEqualTo("erdjan@example.com");
    }

    @Test
    void findByIdThrowsResourceNotFoundWhenMissing() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.findById(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateThrowsDuplicateResourceWhenEmailBelongsToAnotherUser() {
        User existing = new User("Erdjan", "erdjan@example.com");
        existing.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(userRepository.existsByEmailAndIdNot("taken@example.com", 1L)).thenReturn(true);

        assertThatThrownBy(() -> userService.update(1L, new UserRequest("Erdjan", "TAKEN@example.com")))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void deleteRemovesUserWhenNoWalletsExist() {
        User existing = new User("Erdjan", "erdjan@example.com");
        existing.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(walletRepository.existsByUserId(1L)).thenReturn(false);

        userService.delete(1L);

        verify(userRepository).delete(existing);
    }

    @Test
    void deleteThrowsUserHasWalletsExceptionWhenUserOwnsWallets() {
        User existing = new User("Erdjan", "erdjan@example.com");
        existing.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(walletRepository.existsByUserId(1L)).thenReturn(true);

        assertThatThrownBy(() -> userService.delete(1L))
                .isInstanceOf(UserHasWalletsException.class);

        verify(userRepository, never()).delete(any());
    }
}