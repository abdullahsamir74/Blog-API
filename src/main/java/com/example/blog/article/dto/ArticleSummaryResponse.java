package com.example.blog.article.dto;

import com.example.blog.article.Article;
import com.example.blog.article.ArticleStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ArticleSummaryResponse(
        UUID id,
        String title,
        String slug,
        String excerpt,
        ArticleStatus status,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        ArticleAuthorResponse author,
        List<ArticleCategoryResponse> categories
) {
    private static final int EXCERPT_LENGTH = 200;

    public static ArticleSummaryResponse from(Article article, List<ArticleCategoryResponse> categories) {
        return new ArticleSummaryResponse(
                article.getId(),
                article.getTitle(),
                article.getSlug(),
                buildExcerpt(article.getContent()),
                article.getStatus(),
                article.getPublishedAt(),
                article.getCreatedAt(),
                article.getUpdatedAt(),
                ArticleAuthorResponse.from(article.getAuthor()),
                categories
        );
    }

    private static String buildExcerpt(String content) {
        String collapsed = content.strip().replaceAll("\\s+", " ");
        if (collapsed.length() <= EXCERPT_LENGTH) {
            return collapsed;
        }
        int lastSpace = collapsed.lastIndexOf(' ', EXCERPT_LENGTH);
        int cut = lastSpace > EXCERPT_LENGTH / 2 ? lastSpace : EXCERPT_LENGTH;
        return collapsed.substring(0, cut).stripTrailing() + "...";
    }
}
