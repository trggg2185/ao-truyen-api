package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.dto.comment.request.CommentCreationRequest;
import com.example.mymangaapp.mymangaapp.entity.Manga;
import com.example.mymangaapp.mymangaapp.entity.User;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.*;
import com.example.mymangaapp.mymangaapp.security.service.CustomUserDetails;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DraftMangaAccessTest {

    @Mock CommentRepository commentRepository;
    @Mock MangaRepository mangaRepository;
    @Mock ChapterRepository chapterRepository;
    @Mock UserRepository userRepository;
    @Mock TransGroupRepository transGroupRepository;
    @Mock BookmarkRepository bookmarkRepository;
    @Mock ReadingHistoryRepository readingHistoryRepository;
    @Mock ApplicationEventPublisher eventPublisher;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void outsiderCannotReadOrPostCommentsOnZeroChapterDraftManga() {
        var commentService = new CommentService(
                commentRepository, mangaRepository, chapterRepository, userRepository, transGroupRepository, eventPublisher);
        authenticateUser("outsider");
        when(mangaRepository.existsById("draft")).thenReturn(true);
        when(chapterRepository.existsByMangaId("draft")).thenReturn(false);
        when(mangaRepository.isMemberOrLeaderOfAnyGroupOfManga("outsider", "draft", TransGroupStatus.APPROVED))
                .thenReturn(false);

        assertThatThrownBy(() -> commentService.getMangaComments("draft", 0, 20, "desc"))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getResponseCode()).isEqualTo(ResponseCode.MANGA_NOT_FOUND));

        when(userRepository.findByIdForUpdate("outsider"))
                .thenReturn(Optional.of(User.builder().id("outsider").status(UserStatus.ACTIVE).build()));
        when(mangaRepository.findById("draft")).thenReturn(Optional.of(Manga.builder().id("draft").build()));

        assertThatThrownBy(() -> commentService.createMangaComment("draft", new CommentCreationRequest("hi", null)))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getResponseCode()).isEqualTo(ResponseCode.MANGA_NOT_FOUND));
        verify(commentRepository, never()).saveAndFlush(any());
    }

    @Test
    void outsiderCannotBookmarkZeroChapterDraftMangaAndNoMangaLockAcquired() {
        var readingListService = new ReadingListService(
                bookmarkRepository, readingHistoryRepository, mangaRepository, chapterRepository, userRepository);
        authenticateUser("outsider");
        when(userRepository.findByIdForUpdate("outsider"))
                .thenReturn(Optional.of(User.builder().id("outsider").status(UserStatus.ACTIVE).build()));
        when(mangaRepository.existsById("draft")).thenReturn(true);
        when(chapterRepository.existsByMangaId("draft")).thenReturn(false);
        when(mangaRepository.isMemberOrLeaderOfAnyGroupOfManga("outsider", "draft", TransGroupStatus.APPROVED))
                .thenReturn(false);

        assertThatThrownBy(() -> readingListService.addBookmark("draft"))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getResponseCode()).isEqualTo(ResponseCode.MANGA_NOT_FOUND));
        verify(mangaRepository, never()).findForUpdateById(any());
        verify(bookmarkRepository, never()).add(any(), any(), any());
    }

    private static void authenticateUser(String userId) {
        var principal = CustomUserDetails.builder()
                .id(userId)
                .username(userId)
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")))
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }
}
