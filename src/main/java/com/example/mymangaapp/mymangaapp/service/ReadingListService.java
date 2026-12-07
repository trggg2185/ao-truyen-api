package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.dto.chapter.response.ReadingHistoryResponse;
import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.dto.manga.response.MangaSummaryResponse;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.*;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import com.example.mymangaapp.mymangaapp.utils.PaginationUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReadingListService {

    private final BookmarkRepository bookmarks;
    private final ReadingHistoryRepository history;
    private final MangaRepository mangas;
    private final ChapterRepository chapters;
    private final UserRepository users;

    @Transactional
    public void addBookmark(String mangaId) {
        lockManga(mangaId);
        bookmarks.add(UUID.randomUUID().toString(), lockCurrentUser(), mangaId);
    }

    @Transactional
    public void removeBookmark(String mangaId) {
        bookmarks.remove(lockCurrentUser(), mangaId);
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<MangaSummaryResponse> getBookmarks(int page, int size) {
        var pageable = PaginationUtils.createPageable(page, size, null, "createdAt");
        return PaginatedResponse.of(bookmarks.findMangas(SecurityUtils.getCurrentUserId(), pageable));
    }

    @Transactional
    public void saveProgress(String mangaId, String chapterId) {
        lockManga(mangaId);
        String userId = lockCurrentUser();
        if (!chapters.existsByIdAndMangaId(chapterId, mangaId)) {
            throw new AppException(ResponseCode.CHAPTER_NOT_FOUND);
        }
        history.saveProgress(UUID.randomUUID().toString(), userId, mangaId, chapterId);
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<ReadingHistoryResponse> getHistory(int page, int size) {
        var pageable = PaginationUtils.createPageable(page, size, null, "lastReadAt");
        return PaginatedResponse.of(history.findProgress(SecurityUtils.getCurrentUserId(), pageable));
    }

    private void lockManga(String mangaId) {
        mangas.findForUpdateById(mangaId).orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND));
    }

    private String lockCurrentUser() {
        String userId = SecurityUtils.getCurrentUserId();
        var user = users.findByIdForUpdate(userId).orElseThrow(() -> new AppException(ResponseCode.UNAUTHENTICATED));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new AppException(ResponseCode.UNAUTHENTICATED);
        }
        return userId;
    }
}
