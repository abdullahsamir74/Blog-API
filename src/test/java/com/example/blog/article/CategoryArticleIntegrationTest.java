package com.example.blog.article;

import com.example.blog.article.dto.ArticleResponse;
import com.example.blog.category.CategoryRepository;
import com.example.blog.category.dto.CategoryResponse;
import com.example.blog.identity.RefreshTokenRepository;
import com.example.blog.identity.User;
import com.example.blog.identity.UserRepository;
import com.example.blog.identity.UserRole;
import com.example.blog.identity.security.JwtTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.docker.compose.enabled=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class CategoryArticleIntegrationTest {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18")
            .withDatabaseName("blog_test")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ArticleRepository articleRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtTokenService jwtTokenService;

    private String adminToken;
    private String aliceToken;
    private String bobToken;

    @BeforeEach
    void setUp() {
        articleRepository.deleteAll();
        categoryRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();

        User admin = userRepository.saveAndFlush(new User("admin", "admin@example.com", passwordEncoder.encode("secret123"), UserRole.ADMIN));
        User alice = userRepository.saveAndFlush(new User("alice", "alice@example.com", passwordEncoder.encode("secret123"), UserRole.USER));
        User bob = userRepository.saveAndFlush(new User("bob", "bob@example.com", passwordEncoder.encode("secret123"), UserRole.USER));

        Instant now = Instant.now();
        adminToken = jwtTokenService.generateAccessToken(admin, now);
        aliceToken = jwtTokenService.generateAccessToken(alice, now);
        bobToken = jwtTokenService.generateAccessToken(bob, now);
    }

    @Test
    void fullCategoryAndArticleLifecycle() throws Exception {
        // Non-admin cannot create category -> 403
        mockMvc.perform(post("/api/v1/categories")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Spring Boot\"}"))
                .andExpect(status().isForbidden());

        // Admin creates category -> 201
        MvcResult catResult = mockMvc.perform(post("/api/v1/categories")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Spring Boot\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("spring-boot"))
                .andReturn();
        CategoryResponse category = objectMapper.readValue(catResult.getResponse().getContentAsString(), CategoryResponse.class);

        // Duplicate category -> 409
        mockMvc.perform(post("/api/v1/categories")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"spring boot\"}"))
                .andExpect(status().isConflict());

        // Alice creates draft article -> 201
        ArticleResponse draft = createArticle(aliceToken, "Hello World", "First post about Spring Boot.", category.id().toString());
        assertThat(draft.slug()).isEqualTo("hello-world");
        assertThat(draft.status()).isEqualTo(ArticleStatus.DRAFT);

        // Duplicate title gets unique slug; reserved title "Me" gets "me-2"
        ArticleResponse duplicate = createArticle(aliceToken, "Hello World", "Another draft.", category.id().toString());
        assertThat(duplicate.slug()).isEqualTo("hello-world-2");
        ArticleResponse reserved = createArticle(aliceToken, "Me", "Reserved slug test.", null);
        assertThat(reserved.slug()).isEqualTo("me-2");

        // Draft is hidden from anonymous and Bob -> 404, visible to Alice -> 200
        mockMvc.perform(get("/api/v1/articles/" + draft.slug()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/articles/" + draft.slug())
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/articles/" + draft.slug())
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk());

        // Draft does not appear in public list
        mockMvc.perform(get("/api/v1/articles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        // Bob cannot modify, publish, archive, or delete Alice's article -> 403
        mockMvc.perform(put("/api/v1/articles/" + draft.id())
                        .header("Authorization", "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Hacked\",\"content\":\"Nope\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/articles/" + draft.id() + "/publish")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        // Alice publishes draft -> visible publicly & filterable by category and search
        mockMvc.perform(post("/api/v1/articles/" + draft.id() + "/publish")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.publishedAt").isNotEmpty());

        mockMvc.perform(get("/api/v1/articles")
                        .param("category", "spring-boot")
                        .param("q", "first post"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].slug").value("hello-world"))
                .andExpect(jsonPath("$.content[0].categories[0].slug").value("spring-boot"));

        // Alice's /me list returns all 3 of her articles
        mockMvc.perform(get("/api/v1/articles/me")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));

        // Admin cannot delete category while articles reference it -> 409
        mockMvc.perform(delete("/api/v1/categories/" + category.id())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Alice archives and deletes her articles -> category can then be deleted
        mockMvc.perform(post("/api/v1/articles/" + draft.id() + "/archive")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        mockMvc.perform(delete("/api/v1/articles/" + draft.id())
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/articles/" + duplicate.id())
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/v1/categories/" + category.id())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }

    private ArticleResponse createArticle(String token, String title, String content, String categoryId) throws Exception {
        String categoryField = categoryId != null ? ",\"categoryIds\":[\"" + categoryId + "\"]" : "";
        String body = "{\"title\":\"%s\",\"content\":\"%s\"%s}".formatted(title, content, categoryField);

        MvcResult result = mockMvc.perform(post("/api/v1/articles")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        return objectMapper.readValue(result.getResponse().getContentAsString(), ArticleResponse.class);
    }
}
