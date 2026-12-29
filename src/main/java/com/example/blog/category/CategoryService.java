package com.example.blog.category;

import com.example.blog.article.ArticleRepository;
import com.example.blog.category.dto.CategoryResponse;
import com.example.blog.category.dto.CreateCategoryRequest;
import com.example.blog.category.dto.UpdateCategoryRequest;
import com.example.blog.common.SlugUtils;
import com.example.blog.common.exception.ConflictException;
import com.example.blog.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class CategoryService {

    private static final int MAX_SLUG_LENGTH = 100;

    private final CategoryRepository categoryRepository;
    private final ArticleRepository articleRepository;

    public CategoryService(CategoryRepository categoryRepository, ArticleRepository articleRepository) {
        this.categoryRepository = categoryRepository;
        this.articleRepository = articleRepository;
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> listAll() {
        return categoryRepository.findAllByOrderByNameAsc().stream()
                .map(CategoryResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public CategoryResponse getBySlug(String slug) {
        Category category = categoryRepository.findBySlugIgnoreCase(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
        return CategoryResponse.from(category);
    }

    @Transactional
    public CategoryResponse create(CreateCategoryRequest request) {
        String name = request.name().trim();
        String slug = SlugUtils.toSlug(name, MAX_SLUG_LENGTH);

        if (categoryRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("Category name already exists");
        }
        if (categoryRepository.existsBySlugIgnoreCase(slug)) {
            throw new ConflictException("Category slug already exists");
        }

        Category saved = categoryRepository.saveAndFlush(new Category(name, slug));
        return CategoryResponse.from(saved);
    }

    @Transactional
    public CategoryResponse update(UUID id, UpdateCategoryRequest request) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));

        String name = request.name().trim();
        String slug = SlugUtils.toSlug(name, MAX_SLUG_LENGTH);

        if (categoryRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw new ConflictException("Category name already exists");
        }
        if (categoryRepository.existsBySlugIgnoreCaseAndIdNot(slug, id)) {
            throw new ConflictException("Category slug already exists");
        }

        category.update(name, slug);
        return CategoryResponse.from(categoryRepository.saveAndFlush(category));
    }

    @Transactional
    public void delete(UUID id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));

        if (articleRepository.existsByCategoriesId(id)) {
            throw new ConflictException("Category is still assigned to one or more articles");
        }

        categoryRepository.delete(category);
    }
}
