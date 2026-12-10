package com.example.mymangaapp.mymangaapp.controller;

import com.example.mymangaapp.mymangaapp.annotation.RateLimit;
import com.example.mymangaapp.mymangaapp.dto.chapter.request.ReadingHistoryRequest;
import com.example.mymangaapp.mymangaapp.dto.chapter.response.ReadingHistoryResponse;
import com.example.mymangaapp.mymangaapp.dto.common.ApiResponse;
import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.dto.manga.response.MangaSummaryResponse;
import com.example.mymangaapp.mymangaapp.enums.LimitType;
import com.example.mymangaapp.mymangaapp.service.ReadingListService;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ReadingListController {

    ReadingListService readingListService;

    @GetMapping("/mangas/{mangaId}/bookmarks/status")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<Boolean> isBookmarked(@PathVariable String mangaId) {
        return ApiResponse.<Boolean>builder()
                .result(readingListService.isBookmarked(mangaId)).build();
    }

    @PostMapping("/mangas/{mangaId}/bookmarks")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<Void> addBookmark(@PathVariable String mangaId) {
        readingListService.addBookmark(mangaId);
        return ApiResponse.<Void>builder().build();
    }

    @DeleteMapping("/mangas/{mangaId}/bookmarks")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<Void> removeBookmark(@PathVariable String mangaId) {
        readingListService.removeBookmark(mangaId);
        return ApiResponse.<Void>builder().build();
    }

    @GetMapping("/users/me/bookmarks")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<PaginatedResponse<MangaSummaryResponse>> getBookmarks(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "24") int size) {
        return ApiResponse.<PaginatedResponse<MangaSummaryResponse>>builder()
                .result(readingListService.getBookmarks(page, size)).build();
    }

    @PutMapping("/mangas/{mangaId}/reading-history")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<Void> saveProgress(@PathVariable String mangaId,
                                          @Valid @RequestBody ReadingHistoryRequest request) {
        readingListService.saveProgress(mangaId, request.chapterId());
        return ApiResponse.<Void>builder().build();
    }

    @GetMapping("/users/me/reading-history")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<PaginatedResponse<ReadingHistoryResponse>> getHistory(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "24") int size) {
        return ApiResponse.<PaginatedResponse<ReadingHistoryResponse>>builder()
                .result(readingListService.getHistory(page, size)).build();
    }
}
