package com.example.blog.identity.bootstrap;

import com.example.blog.identity.User;
import com.example.blog.identity.UserRepository;
import com.example.blog.identity.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;

@Component
@ConditionalOnProperty(prefix = "app.bootstrap.admin", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(AdminBootstrapProperties.class)
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AdminBootstrapProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapRunner(
            AdminBootstrapProperties properties,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String username = requireNonBlank(properties.username(), "app.bootstrap.admin.username");
        String email = requireNonBlank(properties.email(), "app.bootstrap.admin.email").toLowerCase(Locale.ROOT);
        String password = requireNonBlank(properties.password(), "app.bootstrap.admin.password");

        if ("me".equalsIgnoreCase(username)) {
            throw new IllegalStateException("app.bootstrap.admin.username cannot be the reserved value 'me'");
        }
        if (password.length() < 8) {
            throw new IllegalStateException("app.bootstrap.admin.password must be at least 8 characters long");
        }

        Optional<User> byUsername = userRepository.findByUsernameIgnoreCase(username);
        Optional<User> byEmail = userRepository.findByEmailIgnoreCase(email);

        if (byUsername.isPresent() || byEmail.isPresent()) {
            User existing = byUsername.orElseGet(byEmail::get);
            if (existing.getRole() == UserRole.ADMIN) {
                log.info("Bootstrap admin user '{}' already exists; skipping", existing.getUsername());
            } else {
                log.warn("Bootstrap admin skipped: username/email already belongs to non-ADMIN user '{}'. "
                        + "Promote manually if intended.", existing.getUsername());
            }
            return;
        }

        User admin = new User(username, email, passwordEncoder.encode(password), UserRole.ADMIN);
        userRepository.saveAndFlush(admin);
        log.info("Bootstrapped initial ADMIN user '{}'", username);
    }

    private String requireNonBlank(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " must be set when app.bootstrap.admin.enabled=true");
        }
        return value.trim();
    }
}
