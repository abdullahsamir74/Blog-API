package com.example.blog.comment.dto;

import com.example.blog.identity.User;

import java.util.UUID;

public record CommentAuthorResponse(
        UUID id,
        String username
) {
    public static CommentAuthorResponse from(User user) {
        return new CommentAuthorResponse(user.getId(), user.getUsername());
    }
}
