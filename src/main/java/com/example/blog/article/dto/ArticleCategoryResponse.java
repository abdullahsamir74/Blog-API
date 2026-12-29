package com.example.blog.article.dto;

import com.example.blog.category.Category;

import java.util.UUID;

public record ArticleCategoryResponse(
        UUID id,
        String name,
        String slug
) {
    public static ArticleCategoryResponse from(Category category) {
        return new ArticleCategoryResponse(category.getId(), category.getName(), category.getSlug());
    }
}
