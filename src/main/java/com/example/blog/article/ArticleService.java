package com.example.blog.article;

import com.example.blog.article.dto.ArticleCategoryResponse;
import com.example.blog.article.dto.ArticleResponse;
import com.example.blog.article.dto.ArticleSummaryResponse;
import com.example.blog.article.dto.CreateArticleRequest;
import com.example.blog.article.dto.UpdateArticleRequest;
import com.example.blog.category.Category;
import com.example.blog.category.CategoryRepository;
import com.example.blog.common.SlugUtils;
import com.example.blog.common.exception.ForbiddenException;
import com.example.blog.common.exception.ResourceNotFoundException;
import com.example.blog.identity.User;
import com.example.blog.identity.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ArticleService {

    private static final int MAX_SLUG_LENGTH = 255;
    private static final Set<String> RESERVED_SLUGS = Set.of("me");

    private final ArticleRepository articleRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;

    public ArticleService(
            ArticleRepository articleRepository,
            CategoryRepository categoryRepository,
            UserRepository userRepository
    ) {
        this.articleRepository = articleRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public Page<ArticleSummaryResponse> listPublished(String categorySlug, String search, Pageable pageable) {
        Specification<Article> spec = Specification.allOf(
                ArticleSpecifications.fetchAuthor(),
                ArticleSpecifications.hasStatus(ArticleStatus.PUBLISHED)
        );
        if (categorySlug != null && !categorySlug.isBlank()) {
            spec = spec.and(ArticleSpecifications.inCategory(categorySlug));
        }
        if (search != null && !search.isBlank()) {
            spec = spec.and(ArticleSpecifications.matchesSearch(search));
        }
        return toSummaryPage(articleRepository.findAll(spec, pageable));
    }

    @Transactional(readOnly = true)
    public Page<ArticleSummaryResponse> listMine(UUID currentUserId, ArticleStatus status, Pageable pageable) {
        Specification<Article> spec = Specification.allOf(
                ArticleSpecifications.fetchAuthor(),
                ArticleSpecifications.authoredBy(currentUserId)
        );
        if (status != null) {
            spec = spec.and(ArticleSpecifications.hasStatus(status));
        }
        return toSummaryPage(articleRepository.findAll(spec, pageable));
    }

    @Transactional(readOnly = true)
    public ArticleResponse getBySlug(String slug, UUID currentUserId, boolean isAdmin) {
        Article article = articleRepository.findBySlugIgnoreCase(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Article not found"));

        if (article.getStatus() != ArticleStatus.PUBLISHED) {
            boolean isOwner = currentUserId != null && article.getAuthor().getId().equals(currentUserId);
            if (!isOwner && !isAdmin) {
                throw new ResourceNotFoundException("Article not found");
            }
        }
        return ArticleResponse.from(article);
    }

    @Transactional
    public ArticleResponse create(UUID authorId, CreateArticleRequest request) {
        User author = userRepository.findById(authorId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String title = request.title().trim();
        String slug = generateUniqueSlug(title);
        Set<Category> categories = resolveCategories(request.categoryIds());

        Article article = new Article(author, title, slug, request.content().trim(), categories);
        Article saved = articleRepository.saveAndFlush(article);
        return ArticleResponse.from(saved);
    }

    @Transactional
    public ArticleResponse update(UUID id, UUID currentUserId, boolean isAdmin, UpdateArticleRequest request) {
        Article article = findDetailedOrThrow(id);
        enforceOwnerOrAdmin(article, currentUserId, isAdmin);

        Set<Category> categories = resolveCategories(request.categoryIds());
        article.update(request.title().trim(), request.content().trim(), categories);
        return ArticleResponse.from(articleRepository.saveAndFlush(article));
    }

    @Transactional
    public ArticleResponse publish(UUID id, UUID currentUserId, boolean isAdmin) {
        Article article = findDetailedOrThrow(id);
        enforceOwnerOrAdmin(article, currentUserId, isAdmin);

        article.publish(Instant.now());
        return ArticleResponse.from(articleRepository.saveAndFlush(article));
    }

    @Transactional
    public ArticleResponse archive(UUID id, UUID currentUserId, boolean isAdmin) {
        Article article = findDetailedOrThrow(id);
        enforceOwnerOrAdmin(article, currentUserId, isAdmin);

        article.archive();
        return ArticleResponse.from(articleRepository.saveAndFlush(article));
    }

    @Transactional
    public void delete(UUID id, UUID currentUserId, boolean isAdmin) {
        Article article = findDetailedOrThrow(id);
        enforceOwnerOrAdmin(article, currentUserId, isAdmin);

        articleRepository.delete(article);
    }

    private Article findDetailedOrThrow(UUID id) {
        return articleRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Article not found"));
    }

    private void enforceOwnerOrAdmin(Article article, UUID currentUserId, boolean isAdmin) {
        if (!isAdmin && !article.getAuthor().getId().equals(currentUserId)) {
            throw new ForbiddenException("You do not have permission to modify this article");
        }
    }

    private Set<Category> resolveCategories(Set<UUID> categoryIds) {
        if (categoryIds == null || categoryIds.isEmpty()) {
            return new LinkedHashSet<>();
        }
        List<Category> found = categoryRepository.findByIdIn(categoryIds);
        if (found.size() != categoryIds.size()) {
            throw new ResourceNotFoundException("One or more categories were not found");
        }
        return new LinkedHashSet<>(found);
    }

    private String generateUniqueSlug(String title) {
        String base = SlugUtils.toSlug(title, MAX_SLUG_LENGTH);
        if (!RESERVED_SLUGS.contains(base) && !articleRepository.existsBySlugIgnoreCase(base)) {
            return base;
        }
        int suffix = 2;
        while (true) {
            String postfix = "-" + suffix;
            String candidate = SlugUtils.toSlug(title, MAX_SLUG_LENGTH - postfix.length()) + postfix;
            if (!articleRepository.existsBySlugIgnoreCase(candidate)) {
                return candidate;
            }
            suffix++;
        }
    }

    private Page<ArticleSummaryResponse> toSummaryPage(Page<Article> page) {
        if (page.isEmpty()) {
            return Page.empty(page.getPageable());
        }
        List<UUID> ids = page.getContent().stream()
                .map(Article::getId)
                .toList();

        Map<UUID, List<ArticleCategoryResponse>> categoriesByArticleId = new LinkedHashMap<>();
        for (Article article : articleRepository.findAllWithCategoriesByIdIn(ids)) {
            List<ArticleCategoryResponse> sorted = article.getCategories().stream()
                    .map(ArticleCategoryResponse::from)
                    .sorted(Comparator.comparing(ArticleCategoryResponse::name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
            categoriesByArticleId.put(article.getId(), sorted);
        }

        return page.map(article -> ArticleSummaryResponse.from(
                article,
                categoriesByArticleId.getOrDefault(article.getId(), List.of())
        ));
    }
}
