package com.example.mymangaapp.mymangaapp.utils;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SlugUtilsTest {
    @Test
    void keepsSequenceWithinColumnLength() {
        assertThat(SlugUtils.generateSlug("a".repeat(200), 123, 100))
                .hasSize(100).endsWith("-123");
        assertThat(SlugUtils.generateSlug("!!!", 124, 100)).isEqualTo("untitled-124");
    }
}
