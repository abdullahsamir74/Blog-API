package com.example.blog.identity.dto;

import com.example.blog.identity.User;

import java.time.Instant;
import java.util.UUID;

public record PublicUserResponse(
        UUID id,
        String username,
        Instant createdAt
) {
    public static PublicUserResponse from(User user) {
        return new PublicUserResponse(
                user.getId(),
                user.getUsername(),
                user.getCreatedAt()
        );
    }
}
