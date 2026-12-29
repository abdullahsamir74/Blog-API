package com.example.blog.article;

import com.example.blog.category.Category;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;

import java.util.Locale;
import java.util.UUID;

public final class ArticleSpecifications {

    private ArticleSpecifications() {
    }

    public static Specification<Article> fetchAuthor() {
        return (root, query, cb) -> {
            if (query != null && query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("author", JoinType.INNER);
            }
            return cb.conjunction();
        };
    }

    public static Specification<Article> hasStatus(ArticleStatus status) {
        return (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static Specification<Article> authoredBy(UUID authorId) {
        return (root, query, cb) -> cb.equal(root.get("author").get("id"), authorId);
    }

    public static Specification<Article> inCategory(String categorySlug) {
        String normalized = categorySlug.trim().toLowerCase(Locale.ROOT);
        return (root, query, cb) -> {
            if (query != null) {
                query.distinct(true);
            }
            Join<Article, Category> category = root.join("categories", JoinType.INNER);
            return cb.equal(cb.lower(category.get("slug")), normalized);
        };
    }

    public static Specification<Article> matchesSearch(String search) {
        String pattern = "%" + escapeLikePattern(search.trim().toLowerCase(Locale.ROOT)) + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), pattern, '\\'),
                cb.like(cb.lower(root.get("content")), pattern, '\\')
        );
    }

    static String escapeLikePattern(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
