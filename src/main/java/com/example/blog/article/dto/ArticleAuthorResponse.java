package com.example.blog.article.dto;

import com.example.blog.identity.User;

import java.util.UUID;

public record ArticleAuthorResponse(
        UUID id,
        String username
) {
    public static ArticleAuthorResponse from(User user) {
        return new ArticleAuthorResponse(user.getId(), user.getUsername());
    }
}
