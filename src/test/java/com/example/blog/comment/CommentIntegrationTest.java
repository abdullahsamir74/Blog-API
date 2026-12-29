package com.example.blog.comment;

import com.example.blog.article.Article;
import com.example.blog.article.ArticleRepository;
import com.example.blog.comment.dto.CommentResponse;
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
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.docker.compose.enabled=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class CommentIntegrationTest {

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
    private CommentRepository commentRepository;

    @Autowired
    private ArticleRepository articleRepository;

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
    private Article publishedArticle;
    private Article draftArticle;

    @BeforeEach
    void setUp() {
        commentRepository.deleteAll();
        articleRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();

        User admin = userRepository.saveAndFlush(new User("admin", "admin@example.com", passwordEncoder.encode("secret123"), UserRole.ADMIN));
        User alice = userRepository.saveAndFlush(new User("alice", "alice@example.com", passwordEncoder.encode("secret123"), UserRole.USER));
        User bob = userRepository.saveAndFlush(new User("bob", "bob@example.com", passwordEncoder.encode("secret123"), UserRole.USER));

        Instant now = Instant.now();
        adminToken = jwtTokenService.generateAccessToken(admin, now);
        aliceToken = jwtTokenService.generateAccessToken(alice, now);
        bobToken = jwtTokenService.generateAccessToken(bob, now);

        publishedArticle = new Article(bob, "Published Post", "published-post", "Hello readers!", Set.of());
        publishedArticle.publish(now);
        publishedArticle = articleRepository.saveAndFlush(publishedArticle);

        draftArticle = articleRepository.saveAndFlush(new Article(bob, "Draft Post", "draft-post", "Work in progress.", Set.of()));
    }

    @Test
    void commentLifecycleAndPermissions() throws Exception {
        // Anonymous cannot post comment -> 401
        mockMvc.perform(post("/api/v1/articles/" + publishedArticle.getSlug() + "/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Nice post!\"}"))
                .andExpect(status().isUnauthorized());

        // Blank comment -> 400 ProblemDetail
        mockMvc.perform(post("/api/v1/articles/" + publishedArticle.getSlug() + "/comments")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.content").exists());

        // Commenting on draft: 404 for non-owner, 409 for owner
        mockMvc.perform(post("/api/v1/articles/" + draftArticle.getSlug() + "/comments")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Sneaky comment\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/articles/" + draftArticle.getSlug() + "/comments")
                        .header("Authorization", "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Self note\"}"))
                .andExpect(status().isConflict());

        // Alice comments on Bob's published article -> 201
        MvcResult createdResult = mockMvc.perform(post("/api/v1/articles/" + publishedArticle.getSlug() + "/comments")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Great write-up!\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.author.username").value("alice"))
                .andReturn();
        CommentResponse created = objectMapper.readValue(createdResult.getResponse().getContentAsString(), CommentResponse.class);

        // Anonymous can read comments on published article -> 200
        mockMvc.perform(get("/api/v1/articles/" + publishedArticle.getSlug() + "/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].content").value("Great write-up!"));

        // Bob cannot edit or delete Alice's comment -> 403
        mockMvc.perform(put("/api/v1/comments/" + created.id())
                        .header("Authorization", "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Edited by someone else\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/comments/" + created.id())
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        // Admin cannot edit Alice's comment -> 403
        mockMvc.perform(put("/api/v1/comments/" + created.id())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Admin rewrite\"}"))
                .andExpect(status().isForbidden());

        // Alice edits her comment -> 200
        mockMvc.perform(put("/api/v1/comments/" + created.id())
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Updated write-up praise!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Updated write-up praise!"));

        // Admin moderates (deletes) comment -> 204
        mockMvc.perform(delete("/api/v1/comments/" + created.id())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        // List is now empty
        mockMvc.perform(get("/api/v1/articles/" + publishedArticle.getSlug() + "/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }
}
