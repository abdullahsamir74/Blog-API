package com.example.blog.comment;

import com.example.blog.article.Article;
import com.example.blog.article.ArticleRepository;
import com.example.blog.article.ArticleStatus;
import com.example.blog.comment.dto.CommentResponse;
import com.example.blog.comment.dto.CreateCommentRequest;
import com.example.blog.comment.dto.UpdateCommentRequest;
import com.example.blog.common.exception.ConflictException;
import com.example.blog.common.exception.ForbiddenException;
import com.example.blog.common.exception.ResourceNotFoundException;
import com.example.blog.identity.User;
import com.example.blog.identity.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class CommentService {

    private final CommentRepository commentRepository;
    private final ArticleRepository articleRepository;
    private final UserRepository userRepository;

    public CommentService(
            CommentRepository commentRepository,
            ArticleRepository articleRepository,
            UserRepository userRepository
    ) {
        this.commentRepository = commentRepository;
        this.articleRepository = articleRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public Page<CommentResponse> listByArticleSlug(
            String slug,
            UUID currentUserId,
            boolean isAdmin,
            Pageable pageable
    ) {
        Article article = findVisibleArticle(slug, currentUserId, isAdmin);
        return commentRepository.findByArticleId(article.getId(), pageable)
                .map(CommentResponse::from);
    }

    @Transactional
    public CommentResponse create(
            String slug,
            UUID authorId,
            boolean isAdmin,
            CreateCommentRequest request
    ) {
        Article article = findVisibleArticle(slug, authorId, isAdmin);
        if (article.getStatus() != ArticleStatus.PUBLISHED) {
            throw new ConflictException("Comments can only be posted on published articles");
        }

        User author = userRepository.findById(authorId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Comment saved = commentRepository.saveAndFlush(new Comment(article, author, request.content().trim()));
        return CommentResponse.from(saved);
    }

    @Transactional
    public CommentResponse update(UUID commentId, UUID currentUserId, UpdateCommentRequest request) {
        Comment comment = commentRepository.findWithDetailsById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found"));

        if (!comment.getAuthor().getId().equals(currentUserId)) {
            throw new ForbiddenException("Only the comment author can edit this comment");
        }

        comment.updateContent(request.content().trim());
        return CommentResponse.from(commentRepository.saveAndFlush(comment));
    }

    @Transactional
    public void delete(UUID commentId, UUID currentUserId, boolean isAdmin) {
        Comment comment = commentRepository.findWithDetailsById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found"));

        if (!isAdmin && !comment.getAuthor().getId().equals(currentUserId)) {
            throw new ForbiddenException("You do not have permission to delete this comment");
        }

        commentRepository.delete(comment);
    }

    private Article findVisibleArticle(String slug, UUID currentUserId, boolean isAdmin) {
        Article article = articleRepository.findBySlugIgnoreCase(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Article not found"));

        if (article.getStatus() != ArticleStatus.PUBLISHED) {
            boolean isOwner = currentUserId != null && article.getAuthor().getId().equals(currentUserId);
            if (!isOwner && !isAdmin) {
                throw new ResourceNotFoundException("Article not found");
            }
        }
        return article;
    }
}
