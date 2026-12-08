package com.example.mymangaapp.mymangaapp.dto.comment.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CommentCreationRequest(
        @NotBlank(message = "COMMENT_CONTENT_REQUIRED")
        @Size(max = 1000, message = "COMMENT_CONTENT_INVALID")
        String content,

        String parentCommentId
) {}
