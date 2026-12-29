package com.example.blog.article;

import com.example.blog.article.dto.ArticleResponse;
import com.example.blog.article.dto.ArticleSummaryResponse;
import com.example.blog.article.dto.CreateArticleRequest;
import com.example.blog.article.dto.UpdateArticleRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/articles")
public class ArticleController {

    private final ArticleService articleService;

    public ArticleController(ArticleService articleService) {
        this.articleService = articleService;
    }

    @GetMapping
    public Page<ArticleSummaryResponse> listPublished(
            @RequestParam(required = false) String category,
            @RequestParam(required = false, name = "q") String search,
            @PageableDefault(size = 10, sort = "publishedAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return articleService.listPublished(category, search, pageable);
    }

    @GetMapping("/me")
    public Page<ArticleSummaryResponse> listMine(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) ArticleStatus status,
            @PageableDefault(size = 10, sort = "updatedAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return articleService.listMine(UUID.fromString(jwt.getSubject()), status, pageable);
    }

    @GetMapping("/{slug}")
    public ArticleResponse getBySlug(
            @PathVariable String slug,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication
    ) {
        UUID currentUserId = jwt != null ? UUID.fromString(jwt.getSubject()) : null;
        return articleService.getBySlug(slug, currentUserId, isAdmin(authentication));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ArticleResponse create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateArticleRequest request
    ) {
        return articleService.create(UUID.fromString(jwt.getSubject()), request);
    }

    @PutMapping("/{id}")
    public ArticleResponse update(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication,
            @Valid @RequestBody UpdateArticleRequest request
    ) {
        return articleService.update(id, UUID.fromString(jwt.getSubject()), isAdmin(authentication), request);
    }

    @PostMapping("/{id}/publish")
    public ArticleResponse publish(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication
    ) {
        return articleService.publish(id, UUID.fromString(jwt.getSubject()), isAdmin(authentication));
    }

    @PostMapping("/{id}/archive")
    public ArticleResponse archive(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication
    ) {
        return articleService.archive(id, UUID.fromString(jwt.getSubject()), isAdmin(authentication));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication
    ) {
        articleService.delete(id, UUID.fromString(jwt.getSubject()), isAdmin(authentication));
    }

    private boolean isAdmin(Authentication authentication) {
        if (authentication == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
