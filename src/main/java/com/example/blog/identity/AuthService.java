package com.example.blog.identity;

import com.example.blog.common.exception.ConflictException;
import com.example.blog.common.exception.UnauthorizedException;
import com.example.blog.identity.dto.AuthResponse;
import com.example.blog.identity.dto.LoginRequest;
import com.example.blog.identity.dto.RefreshTokenRequest;
import com.example.blog.identity.dto.RegisterRequest;
import com.example.blog.identity.dto.UserResponse;
import com.example.blog.identity.security.JwtTokenService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final Set<String> RESERVED_USERNAMES = Set.of("me");

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;

    public AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String username = request.username().trim();
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        if (RESERVED_USERNAMES.contains(username.toLowerCase(Locale.ROOT))) {
            throw new ConflictException("Username is reserved");
        }
        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw new ConflictException("Username is already taken");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Email is already registered");
        }

        User user = new User(username, email, passwordEncoder.encode(request.password()), UserRole.USER);
        User saved = userRepository.saveAndFlush(user);

        return issueTokens(saved, UUID.randomUUID(), Instant.now());
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String identifier = request.identifier().trim();
        User user = (identifier.contains("@")
                ? userRepository.findByEmailIgnoreCase(identifier.toLowerCase(Locale.ROOT))
                : userRepository.findByUsernameIgnoreCase(identifier))
                .orElseThrow(() -> new UnauthorizedException("Invalid credentials"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid credentials");
        }

        return issueTokens(user, UUID.randomUUID(), Instant.now());
    }

    @Transactional(noRollbackFor = UnauthorizedException.class)
    public AuthResponse refresh(RefreshTokenRequest request) {
        Instant now = Instant.now();
        String tokenHash = jwtTokenService.hashRefreshToken(request.refreshToken());

        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));

        if (existing.isRevoked()) {
            log.warn("Refresh token reuse detected for userId={} familyId={}; revoking family",
                    existing.getUser().getId(), existing.getFamilyId());
            refreshTokenRepository.revokeFamily(existing.getFamilyId(), now);
            throw new UnauthorizedException("Invalid refresh token");
        }

        if (existing.isExpired(now)) {
            existing.revoke(now);
            throw new UnauthorizedException("Refresh token expired");
        }

        User user = existing.getUser();
        String rawRefreshToken = jwtTokenService.generateOpaqueRefreshToken();
        String newHash = jwtTokenService.hashRefreshToken(rawRefreshToken);

        RefreshToken replacement = refreshTokenRepository.saveAndFlush(new RefreshToken(
                user,
                existing.getFamilyId(),
                newHash,
                now,
                now.plus(jwtTokenService.refreshTokenTtl())
        ));
        existing.rotateTo(now, replacement.getId());

        String accessToken = jwtTokenService.generateAccessToken(user, now);
        return AuthResponse.bearer(
                accessToken,
                jwtTokenService.accessTokenTtlSeconds(),
                rawRefreshToken,
                UserResponse.from(user)
        );
    }

    @Transactional
    public void logout(RefreshTokenRequest request) {
        String tokenHash = jwtTokenService.hashRefreshToken(request.refreshToken());
        refreshTokenRepository.findByTokenHash(tokenHash)
                .filter(token -> !token.isRevoked())
                .ifPresent(token -> token.revoke(Instant.now()));
    }

    private AuthResponse issueTokens(User user, UUID familyId, Instant now) {
        String rawRefreshToken = jwtTokenService.generateOpaqueRefreshToken();
        String tokenHash = jwtTokenService.hashRefreshToken(rawRefreshToken);

        refreshTokenRepository.save(new RefreshToken(
                user,
                familyId,
                tokenHash,
                now,
                now.plus(jwtTokenService.refreshTokenTtl())
        ));

        String accessToken = jwtTokenService.generateAccessToken(user, now);
        return AuthResponse.bearer(
                accessToken,
                jwtTokenService.accessTokenTtlSeconds(),
                rawRefreshToken,
                UserResponse.from(user)
        );
    }
}
