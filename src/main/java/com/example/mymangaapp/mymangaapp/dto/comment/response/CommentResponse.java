package com.example.mymangaapp.mymangaapp.dto.comment.response;

import com.example.mymangaapp.mymangaapp.dto.user.response.UserSummaryResponse;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CommentResponse {

    String id;
    String mangaId;
    String chapterId;
    String parentCommentId;
    String content;
    boolean edited;
    long replyCount;
    Instant createdAt;
    Instant updatedAt;
    CommentAuthorResponse author;
    UserSummaryResponse replyToUser;

    // Constructor cho DTO-based Projection: bình luận gốc chung của truyện (chapterId = null)
    public CommentResponse(
            String id, String mangaId, String content, boolean edited, Instant createdAt, Instant updatedAt,
            String authorId, String authorUsername, String authorDisplayName, String authorAvatar, UserStatus authorStatus
    ) {
        this(id, mangaId, null, null, content, edited, createdAt, updatedAt,
                authorId, authorUsername, authorDisplayName, authorAvatar, authorStatus,
                null, null, null, null, null);
    }

    // Constructor cho DTO-based Projection: bình luận gốc của chương
    public CommentResponse(
            String id, String mangaId, String chapterId, String content, boolean edited, Instant createdAt, Instant updatedAt,
            String authorId, String authorUsername, String authorDisplayName, String authorAvatar, UserStatus authorStatus
    ) {
        this(id, mangaId, chapterId, null, content, edited, createdAt, updatedAt,
                authorId, authorUsername, authorDisplayName, authorAvatar, authorStatus,
                null, null, null, null, null);
    }

    // Constructor đầy đủ cho DTO-based Projection: danh sách phản hồi (kèm replyToUser nếu có)
    public CommentResponse(
            String id, String mangaId, String chapterId, String parentCommentId,
            String content, boolean edited, Instant createdAt, Instant updatedAt,
            String authorId, String authorUsername, String authorDisplayName, String authorAvatar, UserStatus authorStatus,
            String replyToUserId, String replyToUsername, String replyToDisplayName, String replyToAvatar, UserStatus replyToStatus
    ) {
        this.id = id;
        this.mangaId = mangaId;
        this.chapterId = chapterId;
        this.parentCommentId = parentCommentId;
        this.content = content;
        this.edited = edited;
        this.replyCount = 0L;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.author = CommentAuthorResponse.builder()
                .id(authorId)
                .username(authorUsername)
                .displayName(authorDisplayName)
                .avatar(authorAvatar)
                .status(authorStatus)
                .build();
        this.replyToUser = replyToUserId != null
                ? new UserSummaryResponse(replyToUserId, replyToUsername, replyToDisplayName, replyToAvatar, replyToStatus)
                : null;
    }
}
