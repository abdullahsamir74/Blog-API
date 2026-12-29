package com.example.blog.identity.bootstrap;

import com.example.blog.identity.User;
import com.example.blog.identity.UserRepository;
import com.example.blog.identity.UserRole;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminBootstrapRunnerTest {

    @Test
    void createsAdminWhenMissing() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        when(userRepository.findByUsernameIgnoreCase("admin")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase("admin@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("AdminPass123!")).thenReturn("hashed");

        AdminBootstrapRunner runner = new AdminBootstrapRunner(
                new AdminBootstrapProperties(true, "admin", "Admin@Example.com", "AdminPass123!"),
                userRepository,
                passwordEncoder
        );
        runner.run(new DefaultApplicationArguments());

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("admin");
        assertThat(captor.getValue().getEmail()).isEqualTo("admin@example.com");
        assertThat(captor.getValue().getPasswordHash()).isEqualTo("hashed");
        assertThat(captor.getValue().getRole()).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void skipsWhenAdminAlreadyExists() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        User existing = new User("admin", "admin@example.com", "hash", UserRole.ADMIN);
        when(userRepository.findByUsernameIgnoreCase("admin")).thenReturn(Optional.of(existing));

        AdminBootstrapRunner runner = new AdminBootstrapRunner(
                new AdminBootstrapProperties(true, "admin", "admin@example.com", "AdminPass123!"),
                userRepository,
                passwordEncoder
        );
        runner.run(new DefaultApplicationArguments());

        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void doesNotSilentlyPromoteExistingUser() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        User existingUser = new User("admin", "admin@example.com", "hash", UserRole.USER);
        when(userRepository.findByUsernameIgnoreCase("admin")).thenReturn(Optional.of(existingUser));

        AdminBootstrapRunner runner = new AdminBootstrapRunner(
                new AdminBootstrapProperties(true, "admin", "admin@example.com", "AdminPass123!"),
                userRepository,
                passwordEncoder
        );
        runner.run(new DefaultApplicationArguments());

        assertThat(existingUser.getRole()).isEqualTo(UserRole.USER);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsBlankOrShortPasswordAndReservedUsername() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        AdminBootstrapRunner shortPassword = new AdminBootstrapRunner(
                new AdminBootstrapProperties(true, "admin", "admin@example.com", "short"),
                userRepository,
                passwordEncoder
        );
        assertThatThrownBy(() -> shortPassword.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 8 characters");

        AdminBootstrapRunner reserved = new AdminBootstrapRunner(
                new AdminBootstrapProperties(true, "me", "admin@example.com", "AdminPass123!"),
                userRepository,
                passwordEncoder
        );
        assertThatThrownBy(() -> reserved.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reserved");
    }
}
