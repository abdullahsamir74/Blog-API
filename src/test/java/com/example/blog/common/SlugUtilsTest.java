package com.example.blog.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SlugUtilsTest {

    @Test
    void convertsTitleToCleanSlug() {
        assertThat(SlugUtils.toSlug("Hello, Spring Boot 4!", 255)).isEqualTo("hello-spring-boot-4");
        assertThat(SlugUtils.toSlug("  Café & Résumé  ", 255)).isEqualTo("cafe-resume");
        assertThat(SlugUtils.toSlug("!!!", 255)).isEqualTo("item");
    }

    @Test
    void truncatesAndTrimsTrailingHyphen() {
        assertThat(SlugUtils.toSlug("alpha beta gamma", 11)).isEqualTo("alpha-beta");
    }
}
