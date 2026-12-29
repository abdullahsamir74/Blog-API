package com.example.blog.comment;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CommentRepository extends JpaRepository<Comment, UUID> {

    @EntityGraph(attributePaths = "author")
    Page<Comment> findByArticleId(UUID articleId, Pageable pageable);

    @EntityGraph(attributePaths = {"author", "article"})
    Optional<Comment> findWithDetailsById(UUID id);
}
