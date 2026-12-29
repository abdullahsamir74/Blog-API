package com.example.blog.article;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ArticleSpecificationsTest {

    @Test
    void escapesSqlLikeWildcardsAndBackslashes() {
        assertThat(ArticleSpecifications.escapeLikePattern("100%_done\\now"))
                .isEqualTo("100\\%\\_done\\\\now");
    }
}
