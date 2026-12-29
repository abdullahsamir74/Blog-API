package com.example.blog.article;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ArticleRepository extends JpaRepository<Article, UUID>, JpaSpecificationExecutor<Article> {

    @EntityGraph(attributePaths = {"author", "categories"})
    Optional<Article> findBySlugIgnoreCase(String slug);

    @EntityGraph(attributePaths = {"author", "categories"})
    Optional<Article> findWithDetailsById(UUID id);

    @Query("SELECT DISTINCT a FROM Article a LEFT JOIN FETCH a.categories WHERE a.id IN :ids")
    List<Article> findAllWithCategoriesByIdIn(@Param("ids") List<UUID> ids);

    boolean existsBySlugIgnoreCase(String slug);

    boolean existsByCategoriesId(UUID categoryId);
}
