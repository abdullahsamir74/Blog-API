package com.example.blog;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BlogApplicationTests extends AbstractIntegrationTest {

    @Test
    void contextLoadsAndMigrationsApplied() {
        List<String> tables = jdbcTemplate.queryForList(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                """,
                String.class
        );

        assertThat(tables).contains(
                "users",
                "refresh_tokens",
                "articles",
                "categories",
                "article_categories",
                "comments",
                "flyway_schema_history"
        );
    }
}
