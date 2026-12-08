package com.example.mymangaapp.mymangaapp.controller;

import com.example.mymangaapp.mymangaapp.annotation.RateLimit;
import com.example.mymangaapp.mymangaapp.dto.comment.request.CommentCreationRequest;
import com.example.mymangaapp.mymangaapp.dto.comment.request.CommentUpdateRequest;
import com.example.mymangaapp.mymangaapp.dto.comment.response.CommentResponse;
import com.example.mymangaapp.mymangaapp.dto.common.ApiResponse;
import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.enums.LimitType;
import com.example.mymangaapp.mymangaapp.service.CommentService;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class CommentController {

    CommentService commentService;

    @GetMapping("/mangas/{mangaId}/comments")
    @RateLimit(capacity = 60)
    public ApiResponse<PaginatedResponse<CommentResponse>> getMangaComments(
            @PathVariable String mangaId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "desc") String sortDir
    ) {
        return ApiResponse.<PaginatedResponse<CommentResponse>>builder()
                .result(commentService.getMangaComments(mangaId, page, size, sortDir))
                .build();
    }

    @GetMapping("/mangas/{mangaId}/chapters/{chapterId}/comments")
    @RateLimit(capacity = 60)
    public ApiResponse<PaginatedResponse<CommentResponse>> getChapterComments(
            @PathVariable String mangaId,
            @PathVariable String chapterId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "desc") String sortDir
    ) {
        return ApiResponse.<PaginatedResponse<CommentResponse>>builder()
                .result(commentService.getChapterComments(mangaId, chapterId, page, size, sortDir))
                .build();
    }

    @GetMapping("/comments/{commentId}/replies")
    @RateLimit(capacity = 60)
    public ApiResponse<PaginatedResponse<CommentResponse>> getReplies(
            @PathVariable String commentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        return ApiResponse.<PaginatedResponse<CommentResponse>>builder()
                .result(commentService.getReplies(commentId, page, size))
                .build();
    }

    @PostMapping("/mangas/{mangaId}/comments")
    @RateLimit(capacity = 15, limitType = LimitType.USER_ID)
    public ApiResponse<CommentResponse> createMangaComment(
            @PathVariable String mangaId,
            @Valid @RequestBody CommentCreationRequest request
    ) {
        return ApiResponse.<CommentResponse>builder()
                .result(commentService.createMangaComment(mangaId, request))
                .build();
    }

    @PostMapping("/mangas/{mangaId}/chapters/{chapterId}/comments")
    @RateLimit(capacity = 15, limitType = LimitType.USER_ID)
    public ApiResponse<CommentResponse> createChapterComment(
            @PathVariable String mangaId,
            @PathVariable String chapterId,
            @Valid @RequestBody CommentCreationRequest request
    ) {
        return ApiResponse.<CommentResponse>builder()
                .result(commentService.createChapterComment(mangaId, chapterId, request))
                .build();
    }

    @PatchMapping("/comments/{commentId}")
    @RateLimit(capacity = 20, limitType = LimitType.USER_ID)
    public ApiResponse<CommentResponse> updateComment(
            @PathVariable String commentId,
            @Valid @RequestBody CommentUpdateRequest request
    ) {
        return ApiResponse.<CommentResponse>builder()
                .result(commentService.updateComment(commentId, request))
                .build();
    }

    @DeleteMapping("/comments/{commentId}")
    @RateLimit(capacity = 20, limitType = LimitType.USER_ID)
    public ApiResponse<Void> deleteComment(@PathVariable String commentId) {
        commentService.deleteComment(commentId);
        return ApiResponse.<Void>builder().build();
    }
}
