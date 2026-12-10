package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.constant.RoleConstants;
import com.example.mymangaapp.mymangaapp.dto.comment.request.CommentCreationRequest;
import com.example.mymangaapp.mymangaapp.dto.comment.request.CommentUpdateRequest;
import com.example.mymangaapp.mymangaapp.dto.comment.response.CommentAuthorResponse;
import com.example.mymangaapp.mymangaapp.dto.comment.response.CommentResponse;
import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupSummaryResponse;
import com.example.mymangaapp.mymangaapp.dto.user.response.UserSummaryResponse;
import com.example.mymangaapp.mymangaapp.entity.Chapter;
import com.example.mymangaapp.mymangaapp.entity.Comment;
import com.example.mymangaapp.mymangaapp.entity.Manga;
import com.example.mymangaapp.mymangaapp.entity.User;
import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.event.NotificationEvent;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.ChapterRepository;
import com.example.mymangaapp.mymangaapp.repository.CommentRepository;
import com.example.mymangaapp.mymangaapp.repository.MangaRepository;
import com.example.mymangaapp.mymangaapp.repository.TransGroupRepository;
import com.example.mymangaapp.mymangaapp.repository.UserRepository;
import com.example.mymangaapp.mymangaapp.repository.projection.CommentReplyCountProjection;
import com.example.mymangaapp.mymangaapp.repository.projection.UserGroupProjection;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import com.example.mymangaapp.mymangaapp.utils.PaginationUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional(readOnly = true)
public class CommentService {

    CommentRepository commentRepository;
    MangaRepository mangaRepository;
    ChapterRepository chapterRepository;
    UserRepository userRepository;
    TransGroupRepository transGroupRepository;
    ApplicationEventPublisher eventPublisher;

    public PaginatedResponse<CommentResponse> getMangaComments(String mangaId, int page, int size, String sortDir) {
        requireAccessibleManga(mangaId);

        Pageable pageable = PaginationUtils.createPageable(page, size, resolveDirection(sortDir), null, "createdAt");
        Page<CommentResponse> comments = commentRepository.findMangaRootComments(mangaId, pageable);
        attachReplyCounts(comments.getContent());
        attachAuthorBadges(comments.getContent());
        return PaginatedResponse.of(comments);
    }

    public PaginatedResponse<CommentResponse> getChapterComments(
            String mangaId, String chapterId, int page, int size, String sortDir
    ) {
        if (!mangaRepository.existsById(mangaId)) {
            throw new AppException(ResponseCode.MANGA_NOT_FOUND);
        }
        if (!chapterRepository.existsByIdAndMangaId(chapterId, mangaId)) {
            throw new AppException(ResponseCode.CHAPTER_NOT_FOUND);
        }

        Pageable pageable = PaginationUtils.createPageable(page, size, resolveDirection(sortDir), null, "createdAt");
        Page<CommentResponse> comments = commentRepository.findChapterRootComments(mangaId, chapterId, pageable);
        attachReplyCounts(comments.getContent());
        attachAuthorBadges(comments.getContent());
        return PaginatedResponse.of(comments);
    }

    public PaginatedResponse<CommentResponse> getReplies(String commentId, int page, int size) {
        Comment parent = commentRepository.findWithRelationsById(commentId)
                .orElseThrow(() -> new AppException(ResponseCode.COMMENT_NOT_FOUND));
        if (!chapterRepository.existsByMangaId(parent.getManga().getId())
                && !canViewMangaDraft(parent.getManga().getId())) {
            throw new AppException(ResponseCode.COMMENT_NOT_FOUND);
        }

        Pageable pageable = PaginationUtils.createPageable(page, size, Sort.Direction.ASC, null, "createdAt");
        Page<CommentResponse> replies = commentRepository.findReplies(commentId, pageable);
        attachAuthorBadges(replies.getContent());
        return PaginatedResponse.of(replies);
    }

    @Transactional
    public CommentResponse createMangaComment(String mangaId, CommentCreationRequest request) {
        return createComment(mangaId, null, request);
    }

    @Transactional
    public CommentResponse createChapterComment(String mangaId, String chapterId, CommentCreationRequest request) {
        return createComment(mangaId, chapterId, request);
    }

    @Transactional
    public CommentResponse updateComment(String commentId, CommentUpdateRequest request) {
        User currentUser = lockActiveCurrentUser();
        Comment comment = commentRepository.findWithRelationsById(commentId)
                .orElseThrow(() -> new AppException(ResponseCode.COMMENT_NOT_FOUND));

        if (!comment.getUser().getId().equals(currentUser.getId())) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        String trimmed = request.content().trim();
        if (!trimmed.equals(comment.getContent())) {
            comment.setContent(trimmed);
            comment.setEdited(true);
            commentRepository.saveAndFlush(comment);
        }

        long replyCount = comment.getParentComment() == null
                ? commentRepository.countByParentCommentId(comment.getId())
                : 0L;
        CommentResponse response = toResponse(comment, replyCount);
        attachAuthorBadges(List.of(response));
        return response;
    }

    @Transactional
    public void deleteComment(String commentId) {
        String currentUserId = SecurityUtils.getCurrentUserId();
        Comment comment = commentRepository.findWithRelationsById(commentId)
                .orElseThrow(() -> new AppException(ResponseCode.COMMENT_NOT_FOUND));

        boolean isAuthor = comment.getUser().getId().equals(currentUserId);
        boolean isAdmin = SecurityUtils.isAdmin();
        boolean isMangaLeader = !isAuthor && !isAdmin
                && mangaRepository.isLeaderOfManga(currentUserId, comment.getManga().getId(), TransGroupStatus.APPROVED);

        if (!isAuthor && !isAdmin && !isMangaLeader) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        commentRepository.delete(comment);
        commentRepository.flush();

        if (!isAuthor && comment.getUser().getStatus() == UserStatus.ACTIVE) {
            String targetUrl = comment.getChapter() != null
                    ? "/mangas/" + comment.getManga().getSlug() + "/read/" + comment.getChapter().getId()
                    : "/mangas/" + comment.getManga().getSlug();
            String location = comment.getChapter() != null
                    ? "Chương " + comment.getChapter().getChapterIndex() + " của \"" + comment.getManga().getName() + "\""
                    : "\"" + comment.getManga().getName() + "\"";
            eventPublisher.publishEvent(NotificationEvent.builder()
                    .type(NotificationType.COMMENT_DELETED)
                    .actorId(currentUserId)
                    .title("Bình luận của bạn đã bị xóa")
                    .message("Một bình luận của bạn tại " + location + " đã bị quản trị viên hoặc trưởng nhóm dịch xóa.")
                    .targetUrl(targetUrl)
                    .directRecipientIds(Set.of(comment.getUser().getId()))
                    .build());
        }
    }

    private CommentResponse createComment(String mangaId, String chapterId, CommentCreationRequest request) {
        User author = lockActiveCurrentUser();
        Manga manga = mangaRepository.findById(mangaId)
                .orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND));
        if (chapterId == null && !chapterRepository.existsByMangaId(mangaId) && !canViewMangaDraft(mangaId)) {
            throw new AppException(ResponseCode.MANGA_NOT_FOUND);
        }
        Chapter chapter = chapterId != null
                ? chapterRepository.findByIdAndMangaId(chapterId, mangaId)
                        .orElseThrow(() -> new AppException(ResponseCode.CHAPTER_NOT_FOUND))
                : null;

        Comment effectiveParent = null;
        User replyToUser = null;
        if (request.parentCommentId() != null && !request.parentCommentId().isBlank()) {
            Comment target = commentRepository.findWithRelationsById(request.parentCommentId().trim())
                    .orElseThrow(() -> new AppException(ResponseCode.COMMENT_NOT_FOUND));

            String targetChapterId = target.getChapter() != null ? target.getChapter().getId() : null;
            if (!target.getManga().getId().equals(mangaId) || !Objects.equals(targetChapterId, chapterId)) {
                throw new AppException(ResponseCode.COMMENT_PARENT_SCOPE_MISMATCH);
            }

            // Làm phẳng reply cấp 2 về bình luận gốc và giữ thông tin người được trả lời
            if (target.getParentComment() != null) {
                effectiveParent = target.getParentComment();
                replyToUser = target.getUser();
            } else {
                effectiveParent = target;
            }
        }

        Comment saved = commentRepository.saveAndFlush(Comment.builder()
                .user(author)
                .manga(manga)
                .chapter(chapter)
                .parentComment(effectiveParent)
                .replyToUser(replyToUser)
                .content(request.content().trim())
                .edited(false)
                .build());

        publishCommentNotifications(saved, author, manga, chapter, effectiveParent, replyToUser);

        CommentResponse response = toResponse(saved, 0L);
        attachAuthorBadges(List.of(response));
        return response;
    }

    private void publishCommentNotifications(
            Comment saved, User author, Manga manga, Chapter chapter, Comment effectiveParent, User replyToUser
    ) {
        String authorName = author.getDisplayName() != null && !author.getDisplayName().isBlank()
                ? author.getDisplayName() : author.getUsername();
        String targetUrl = chapter != null
                ? "/mangas/" + manga.getSlug() + "/read/" + chapter.getId()
                : "/mangas/" + manga.getSlug();
        String location = chapter != null
                ? "Chương " + chapter.getChapterIndex() + " - " + manga.getName()
                : manga.getName();
        String snippet = saved.getContent().length() > 120
                ? saved.getContent().substring(0, 119) + "…"
                : saved.getContent();

        Set<String> replyRecipients = new LinkedHashSet<>();
        if (effectiveParent != null) {
            if (effectiveParent.getUser().getStatus() == UserStatus.ACTIVE) {
                replyRecipients.add(effectiveParent.getUser().getId());
            }
            if (replyToUser != null && replyToUser.getStatus() == UserStatus.ACTIVE) {
                replyRecipients.add(replyToUser.getId());
            }
            replyRecipients.remove(author.getId());

            if (!replyRecipients.isEmpty()) {
                eventPublisher.publishEvent(NotificationEvent.builder()
                        .type(NotificationType.COMMENT_REPLIED)
                        .actorId(author.getId())
                        .title(authorName + " đã trả lời bình luận của bạn")
                        .message("Tại " + location + ": \"" + snippet + "\"")
                        .targetUrl(targetUrl)
                        .directRecipientIds(replyRecipients)
                        .build());
            }
        }

        // Gửi tới Leader + Member nhóm dịch truyện này, loại bỏ người đã nhận COMMENT_REPLIED để tránh trùng
        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.MANGA_COMMENTED)
                .actorId(author.getId())
                .title(authorName + " đã bình luận tại " + location)
                .message("\"" + snippet + "\"")
                .targetUrl(targetUrl)
                .teamMangaId(manga.getId())
                .excludeUserIds(replyRecipients)
                .build());
    }

    private void attachReplyCounts(List<CommentResponse> comments) {
        if (comments.isEmpty()) {
            return;
        }
        List<String> parentIds = comments.stream().map(CommentResponse::getId).toList();
        Map<String, Long> countByParentId = commentRepository.countRepliesByParentIds(parentIds).stream()
                .collect(Collectors.toMap(
                        CommentReplyCountProjection::getParentId,
                        CommentReplyCountProjection::getReplyCount
                ));
        comments.forEach(comment -> comment.setReplyCount(countByParentId.getOrDefault(comment.getId(), 0L)));
    }

    private void attachAuthorBadges(List<CommentResponse> comments) {
        if (comments.isEmpty()) {
            return;
        }
        Set<String> authorIds = comments.stream()
                .map(CommentResponse::getAuthor)
                .filter(author -> author != null && author.getStatus() != UserStatus.DELETED)
                .map(CommentAuthorResponse::getId)
                .collect(Collectors.toSet());
        if (authorIds.isEmpty()) {
            return;
        }

        Set<String> adminIds = userRepository.findUserIdsWithRole(authorIds, RoleConstants.ADMIN);
        Map<String, TransGroupSummaryResponse> leaderGroups = transGroupRepository
                .findLeaderGroupsByUserIds(authorIds, TransGroupStatus.APPROVED)
                .stream()
                .collect(Collectors.toMap(
                        UserGroupProjection::getUserId,
                        CommentService::toGroupSummary,
                        (first, ignored) -> first
                ));
        Map<String, TransGroupSummaryResponse> memberGroups = transGroupRepository
                .findMemberGroupsByUserIds(authorIds, TransGroupStatus.APPROVED)
                .stream()
                .collect(Collectors.toMap(
                        UserGroupProjection::getUserId,
                        CommentService::toGroupSummary,
                        (first, ignored) -> first
                ));

        for (CommentResponse comment : comments) {
            CommentAuthorResponse author = comment.getAuthor();
            if (author == null || author.getStatus() == UserStatus.DELETED) {
                continue;
            }
            author.setAdmin(adminIds.contains(author.getId()));
            TransGroupSummaryResponse leaderGroup = leaderGroups.get(author.getId());
            if (leaderGroup != null) {
                author.setGroupRole("LEADER");
                author.setTransGroup(leaderGroup);
                continue;
            }
            TransGroupSummaryResponse memberGroup = memberGroups.get(author.getId());
            if (memberGroup != null) {
                author.setGroupRole("MEMBER");
                author.setTransGroup(memberGroup);
            }
        }
    }

    private void requireAccessibleManga(String mangaId) {
        if (!mangaRepository.existsById(mangaId)) {
            throw new AppException(ResponseCode.MANGA_NOT_FOUND);
        }
        if (!chapterRepository.existsByMangaId(mangaId) && !canViewMangaDraft(mangaId)) {
            throw new AppException(ResponseCode.MANGA_NOT_FOUND);
        }
    }

    private boolean canViewMangaDraft(String mangaId) {
        if (SecurityUtils.isAdmin()) {
            return true;
        }
        return SecurityUtils.findCurrentUserId()
                .map(userId -> mangaRepository.isMemberOrLeaderOfAnyGroupOfManga(userId, mangaId, TransGroupStatus.APPROVED))
                .orElse(false);
    }

    private User lockActiveCurrentUser() {
        String userId = SecurityUtils.getCurrentUserId();
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new AppException(ResponseCode.UNAUTHENTICATED));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new AppException(ResponseCode.UNAUTHENTICATED);
        }
        return user;
    }

    private static Sort.Direction resolveDirection(String sortDir) {
        return "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
    }

    private static CommentResponse toResponse(Comment comment, long replyCount) {
        return CommentResponse.builder()
                .id(comment.getId())
                .mangaId(comment.getManga().getId())
                .chapterId(comment.getChapter() != null ? comment.getChapter().getId() : null)
                .parentCommentId(comment.getParentComment() != null ? comment.getParentComment().getId() : null)
                .content(comment.getContent())
                .edited(comment.isEdited())
                .replyCount(replyCount)
                .createdAt(comment.getCreatedAt())
                .updatedAt(comment.getUpdatedAt())
                .author(toAuthorResponse(comment.getUser()))
                .replyToUser(comment.getReplyToUser() != null ? toUserSummary(comment.getReplyToUser()) : null)
                .build();
    }

    private static CommentAuthorResponse toAuthorResponse(User user) {
        return CommentAuthorResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .displayName(user.getDisplayName())
                .avatar(user.getAvatar())
                .status(user.getStatus())
                .build();
    }

    private static TransGroupSummaryResponse toGroupSummary(UserGroupProjection projection) {
        return new TransGroupSummaryResponse(
                projection.getGroupId(),
                projection.getGroupName(),
                projection.getGroupSlug(),
                projection.getGroupAvatar()
        );
    }

    private static UserSummaryResponse toUserSummary(User user) {
        return UserSummaryResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .displayName(user.getDisplayName())
                .avatar(user.getAvatar())
                .status(user.getStatus())
                .build();
    }
}
