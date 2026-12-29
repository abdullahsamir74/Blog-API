package com.example.blog.article.dto;

import com.example.blog.article.Article;
import com.example.blog.article.ArticleStatus;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public record ArticleResponse(
        UUID id,
        String title,
        String slug,
        String content,
        ArticleStatus status,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        ArticleAuthorResponse author,
        List<ArticleCategoryResponse> categories
) {
    public static ArticleResponse from(Article article) {
        List<ArticleCategoryResponse> sortedCategories = article.getCategories().stream()
                .map(ArticleCategoryResponse::from)
                .sorted(Comparator.comparing(ArticleCategoryResponse::name, String.CASE_INSENSITIVE_ORDER))
                .toList();

        return new ArticleResponse(
                article.getId(),
                article.getTitle(),
                article.getSlug(),
                article.getContent(),
                article.getStatus(),
                article.getPublishedAt(),
                article.getCreatedAt(),
                article.getUpdatedAt(),
                ArticleAuthorResponse.from(article.getAuthor()),
                sortedCategories
        );
    }
}
