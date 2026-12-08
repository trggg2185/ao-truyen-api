package com.example.mymangaapp.mymangaapp.utils;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Arrays;

public final class PaginationUtils {

    private static final int MAX_PAGE_SIZE = 50;

    private PaginationUtils() {}

    public static Pageable createPageable(int page, int size, String sortBy,
                                          String defaultSort, String... allowedSorts) {
        return createPageable(page, size, Sort.Direction.DESC, sortBy, defaultSort, allowedSorts);
    }

    public static Pageable createPageable(int page, int size, Sort.Direction direction, String sortBy,
                                          String defaultSort, String... allowedSorts) {
        int safeSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        int safePage = Math.clamp(page, 0, (Integer.MAX_VALUE - 1) / safeSize);
        String field = Arrays.asList(allowedSorts).contains(sortBy) ? sortBy : defaultSort;
        return PageRequest.of(safePage, safeSize, Sort.by(direction, field, "id"));
    }
}
