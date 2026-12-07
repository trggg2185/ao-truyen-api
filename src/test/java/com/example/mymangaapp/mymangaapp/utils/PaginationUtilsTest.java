package com.example.mymangaapp.mymangaapp.utils;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaginationUtilsTest {

    @Test
    void appliesEndpointSortAndPaginationBounds() {
        var chapters = PaginationUtils.createPageable(-1, 999, "latestChapterAt", "chapterIndex", "views");
        assertThat(chapters.getPageNumber()).isZero();
        assertThat(chapters.getPageSize()).isEqualTo(50);
        assertThat(chapters.getSort().getOrderFor("chapterIndex")).isNotNull();
        assertThat(chapters.getSort().getOrderFor("id")).isNotNull();
        assertThat(chapters.getSort().getOrderFor("latestChapterAt")).isNull();

        var mangas = PaginationUtils.createPageable(Integer.MAX_VALUE, 0, "totalViews", "createdAt", "totalViews");
        assertThat(mangas.getPageSize()).isOne();
        assertThat(mangas.getSort().getOrderFor("totalViews")).isNotNull();
        assertThat(mangas.getPageNumber()).isLessThan(Integer.MAX_VALUE);
    }
}
