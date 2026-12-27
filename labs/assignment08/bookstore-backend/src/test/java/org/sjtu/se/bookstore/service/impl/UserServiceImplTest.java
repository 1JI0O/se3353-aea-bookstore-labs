package org.sjtu.se.bookstore.service.impl;

import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.dto.LoginRequest;
import org.sjtu.se.bookstore.dto.RegisterRequest;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.repository.UserRepository;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceImplTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserServiceImpl userService = new UserServiceImpl(userRepository);

    @Test
    void registerSavesNewUserWhenUsernameIsAvailable() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("alice");
        request.setPassword("123456");
        request.setConfirmPassword("123456");
        request.setEmail("alice@example.com");

        User savedUser = new User();
        savedUser.setId(1L);
        savedUser.setUsername("alice");
        savedUser.setPassword("123456");
        savedUser.setEmail("alice@example.com");

        when(userRepository.findByUsername("alice")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        User result = userService.register(request);

        assertEquals(1L, result.getId());
        assertEquals("alice", result.getUsername());
        verify(userRepository).save(any(User.class));
    }

    @Test
    void registerRejectsDuplicateUsername() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("demo");
        request.setPassword("123456");
        request.setConfirmPassword("123456");
        request.setEmail("demo@example.com");

        User existingUser = new User();
        existingUser.setUsername("demo");
        when(userRepository.findByUsername("demo")).thenReturn(Optional.of(existingUser));

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> userService.register(request)
        );

        assertEquals("用户名已存在", exception.getMessage());
    }

    @Test
    void loginRejectsWrongPassword() {
        LoginRequest request = new LoginRequest();
        request.setUsername("demo");
        request.setPassword("wrong");

        User existingUser = new User();
        existingUser.setUsername("demo");
        existingUser.setPassword("123456");
        when(userRepository.findByUsername("demo")).thenReturn(Optional.of(existingUser));

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> userService.login(request)
        );

        assertEquals("用户名或密码错误", exception.getMessage());
    }

    @Test
    void registerDefaultsNicknameToUsernameAndUpdateKeepsUsername() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("bob");
        request.setPassword("123456");
        request.setConfirmPassword("123456");
        request.setEmail("bob@example.com");
        when(userRepository.findByUsername("bob")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertEquals("bob", userService.register(request).getNickname());

        User stored = new User();
        stored.setId(7L);
        stored.setUsername("bob");
        stored.setNickname("bob");
        when(userRepository.findById(7L)).thenReturn(Optional.of(stored));
        User updated = userService.updateNickname(7L, "  爱读书的鲍勃 ");
        assertEquals("爱读书的鲍勃", updated.getNickname());
        assertEquals("bob", updated.getUsername());
        assertThrows(IllegalArgumentException.class, () -> userService.updateNickname(7L, " "));
        assertThrows(IllegalArgumentException.class, () -> userService.updateNickname(7L, "x".repeat(65)));
    }
}
