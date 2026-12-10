package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.dto.chapter.request.ChapterRequest;
import com.example.mymangaapp.mymangaapp.dto.chapter.request.ChapterUpdateRequest;
import com.example.mymangaapp.mymangaapp.dto.chapter.response.ChapterResponse;
import com.example.mymangaapp.mymangaapp.dto.chapter.response.ChapterSummaryResponse;
import com.example.mymangaapp.mymangaapp.dto.chapter.response.PageResponse;
import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.entity.Chapter;
import com.example.mymangaapp.mymangaapp.entity.Manga;
import com.example.mymangaapp.mymangaapp.entity.Page;
import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.event.NotificationEvent;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.mapper.ChapterMapper;
import com.example.mymangaapp.mymangaapp.repository.ChapterRepository;
import com.example.mymangaapp.mymangaapp.repository.MangaRepository;
import com.example.mymangaapp.mymangaapp.repository.PageRepository;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import com.example.mymangaapp.mymangaapp.service.storage.StorageCleanup;
import com.example.mymangaapp.mymangaapp.service.storage.StorageService;
import com.example.mymangaapp.mymangaapp.utils.PaginationUtils;
import com.example.mymangaapp.mymangaapp.utils.StorageKeysUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChapterService {

    private final ChapterRepository chapterRepository;
    private final MangaRepository mangaRepository;
    private final PageRepository pageRepository;
    private final ChapterMapper chapterMapper;
    private final PageService pageService;
    private final StorageService storageService;
    private final StorageCleanup storageCleanup;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactions;

    @PreAuthorize("@chapterSec.canModifyChapter(#mangaId)")
    public ChapterResponse createChapter(String mangaId, ChapterRequest request) {
        if (!mangaRepository.existsById(mangaId)) {
            throw new AppException(ResponseCode.MANGA_NOT_FOUND);
        }
        requireFreeIndex(mangaId, request.getChapterIndex());

        String chapterId = UUID.randomUUID().toString();
        String prefix = StorageKeysUtils.chapterPrefix(mangaId, chapterId);
        List<String> destKeys = request.getPageUrls().stream()
                .map(ignored -> prefix + StorageKeysUtils.newFileName())
                .toList();
        // Copy ảnh R2 NGOÀI transaction DB để không giữ khoá FOR UPDATE và connection HikariCP
        List<String> promotedUrls = storageService.promoteTmpFiles(request.getPageUrls(), destKeys);

        try {
            return transactions.execute(status -> {
                Manga manga = lockManga(mangaId);
                requireCanModifyInTx(mangaId);
                requireFreeIndex(mangaId, request.getChapterIndex());

                Chapter chapter = chapterMapper.toChapter(request);
                chapter.setId(chapterId);
                chapter.setManga(manga);
                for (int i = 0; i < promotedUrls.size(); i++) {
                    chapter.getPages().add(Page.builder()
                            .chapter(chapter)
                            .pageNumber(i + 1)
                            .imageUrl(promotedUrls.get(i))
                            .build());
                }
                chapterRepository.saveAndFlush(chapter);

                manga.setLatestChapterAt(chapter.getCreatedAt());
                manga.setLatestChapterIndex(chapter.getChapterIndex());

                String chapterTitle = chapter.getTitle() != null && !chapter.getTitle().isBlank()
                        ? "Chương " + chapter.getChapterIndex() + ": " + chapter.getTitle()
                        : "Chương " + chapter.getChapterIndex();
                eventPublisher.publishEvent(NotificationEvent.builder()
                        .type(NotificationType.NEW_CHAPTER)
                        .actorId(SecurityUtils.findCurrentUserId().orElse(null))
                        .title(manga.getName() + " có chương mới")
                        .message("Đã đăng " + chapterTitle + ".")
                        .targetUrl("/mangas/" + manga.getSlug() + "/read/" + chapter.getId())
                        .bookmarkMangaId(manga.getId())
                        .build());

                return withNavigation(mangaId, chapterMapper.toChapterResponse(chapter));
            });
        } catch (RuntimeException ex) {
            storageService.deleteUrlsAsync(promotedUrls, prefix);
            throw ex;
        }
    }

    @PreAuthorize("@chapterSec.canModifyChapter(#mangaId)")
    public ChapterResponse updateChapter(String mangaId, String chapterId, ChapterUpdateRequest request) {
        ChapterResponse snapshot = chapterRepository.findResponse(chapterId, mangaId)
                .orElseThrow(() -> new AppException(
                        mangaRepository.existsById(mangaId) ? ResponseCode.CHAPTER_NOT_FOUND : ResponseCode.MANGA_NOT_FOUND));

        if (request.getChapterIndex() != null && !request.getChapterIndex().equals(snapshot.getChapterIndex())) {
            requireFreeIndex(mangaId, request.getChapterIndex());
        }

        String prefix = StorageKeysUtils.chapterPrefix(mangaId, chapterId);
        List<String> finalUrls = null;
        List<String> newlyPromoted = List.of();
        Set<String> promotedSet = Set.of();

        if (request.getPageUrls() != null) {
            Set<String> existingSnapshot = new HashSet<>(pageRepository.findImageUrlsByChapterId(chapterId));
            List<String> requested = request.getPageUrls();
            finalUrls = new ArrayList<>(requested);
            List<String> tempUrls = new ArrayList<>();
            List<String> destKeys = new ArrayList<>();
            List<Integer> positions = new ArrayList<>();

            for (int i = 0; i < requested.size(); i++) {
                String url = requested.get(i);
                if (!existingSnapshot.contains(url)) {
                    tempUrls.add(url);
                    destKeys.add(prefix + StorageKeysUtils.newFileName());
                    positions.add(i);
                }
            }
            if (!tempUrls.isEmpty()) {
                newlyPromoted = storageService.promoteTmpFiles(tempUrls, destKeys);
                promotedSet = new HashSet<>(newlyPromoted);
                for (int i = 0; i < newlyPromoted.size(); i++) {
                    finalUrls.set(positions.get(i), newlyPromoted.get(i));
                }
            }
        }

        final List<String> resolvedUrls = finalUrls;
        final Set<String> resolvedPromotedSet = promotedSet;
        try {
            return transactions.execute(status -> {
                Manga manga = lockManga(mangaId);
                requireCanModifyInTx(mangaId);
                Chapter chapter = findChapter(mangaId, chapterId);

                Integer index = request.getChapterIndex();
                if (index != null && !index.equals(chapter.getChapterIndex())) {
                    requireFreeIndex(mangaId, index);
                    chapter.setChapterIndex(index);
                    updateLatestChapter(manga);
                }
                if (request.getTitle() != null) {
                    chapter.setTitle(request.getTitle());
                }
                if (resolvedUrls != null) {
                    applyResolvedPages(chapter, resolvedUrls, resolvedPromotedSet, prefix);
                    chapter.setUpdatedAt(Instant.now());
                }

                chapterRepository.flush();
                return withNavigation(mangaId, chapterMapper.toChapterResponse(chapter));
            });
        } catch (RuntimeException ex) {
            storageService.deleteUrlsAsync(newlyPromoted, prefix);
            throw ex;
        }
    }

    @PreAuthorize("@chapterSec.canModifyChapter(#mangaId)")
    @Transactional
    public void deleteChapterById(String mangaId, String chapterId) {
        Manga manga = lockManga(mangaId);
        requireCanModifyInTx(mangaId);
        Chapter chapter = findChapter(mangaId, chapterId);
        long chapterViews = chapter.getViews() == null ? 0 : chapter.getViews();
        long mangaViews = manga.getTotalViews() == null ? 0 : manga.getTotalViews();
        manga.setTotalViews(Math.max(0, mangaViews - chapterViews));

        // Bulk delete để tránh N+1 lệnh DELETE cho tối đa 150 page
        pageRepository.deleteAllByChapterId(chapterId);
        chapterRepository.deleteRowById(chapterId);
        chapterRepository.flush();
        updateLatestChapter(manga);
        storageCleanup.deletePrefixAfterCommit(StorageKeysUtils.chapterPrefix(mangaId, chapterId));
    }

    @Transactional(readOnly = true)
    public ChapterResponse getChapter(String mangaId, String chapterId) {
        ChapterResponse response = chapterRepository.findResponse(chapterId, mangaId)
                .orElseThrow(() -> new AppException(ResponseCode.CHAPTER_NOT_FOUND));
        response.setPageUrls(pageService.getAllPagesByChapterId(chapterId, "pageNumber")
                .stream().map(PageResponse::getImageUrl).toList());
        return withNavigation(mangaId, response);
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<ChapterSummaryResponse> getAllChaptersByMangaId(
            String mangaId, int page, int size, String sortBy) {
        if (!mangaRepository.existsById(mangaId)) {
            throw new AppException(ResponseCode.MANGA_NOT_FOUND);
        }
        if (!chapterRepository.existsByMangaId(mangaId) && !canViewDraft(mangaId)) {
            throw new AppException(ResponseCode.MANGA_NOT_FOUND);
        }
        var pageable = PaginationUtils.createPageable(page, size, sortBy,
                "chapterIndex", "createdAt", "updatedAt", "views");
        return PaginatedResponse.of(chapterRepository.findSummariesByMangaId(mangaId, pageable));
    }

    private void requireCanModifyInTx(String mangaId) {
        if (SecurityUtils.isAdmin()) return;
        String userId = SecurityUtils.getCurrentUserId();
        if (!mangaRepository.isMemberOrLeaderOfAnyGroupOfManga(userId, mangaId, TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }
    }

    private boolean canViewDraft(String mangaId) {
        if (SecurityUtils.isAdmin()) return true;
        return SecurityUtils.findCurrentUserId()
                .map(userId -> mangaRepository.isMemberOrLeaderOfAnyGroupOfManga(userId, mangaId, TransGroupStatus.APPROVED))
                .orElse(false);
    }

    private Manga lockManga(String mangaId) {
        return mangaRepository.findForUpdateById(mangaId)
                .orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND));
    }

    private Chapter findChapter(String mangaId, String chapterId) {
        return chapterRepository.findByIdAndMangaId(chapterId, mangaId)
                .orElseThrow(() -> new AppException(ResponseCode.CHAPTER_NOT_FOUND));
    }

    private void requireFreeIndex(String mangaId, int index) {
        if (chapterRepository.existsByMangaIdAndChapterIndex(mangaId, index)) {
            throw new AppException(ResponseCode.CHAPTER_INDEX_ALREADY_EXISTED);
        }
    }

    private void updateLatestChapter(Manga manga) {
        Chapter latest = chapterRepository.findFirstByMangaIdOrderByCreatedAtDescIdDesc(manga.getId()).orElse(null);
        manga.setLatestChapterAt(latest == null ? null : latest.getCreatedAt());
        manga.setLatestChapterIndex(latest == null ? null : latest.getChapterIndex());
    }

    private ChapterResponse withNavigation(String mangaId, ChapterResponse chapter) {
        var one = PageRequest.of(0, 1);
        chapter.setPrevChapterId(chapterRepository.findPreviousIds(mangaId, chapter.getChapterIndex(), one)
                .stream().findFirst().orElse(null));
        chapter.setNextChapterId(chapterRepository.findNextIds(mangaId, chapter.getChapterIndex(), one)
                .stream().findFirst().orElse(null));
        return chapter;
    }

    private void applyResolvedPages(Chapter chapter, List<String> finalUrls, Set<String> promotedSet, String prefix) {
        List<Page> pages = chapter.getPages();
        var existing = new HashSet<>(pages.stream().map(Page::getImageUrl).toList());

        for (String url : finalUrls) {
            if (!promotedSet.contains(url) && !existing.contains(url)) {
                throw new AppException(ResponseCode.FILE_INVALID);
            }
        }

        // Preserve the page-number rows to avoid transient unique-key collisions during a reorder.
        int retained = Math.min(pages.size(), finalUrls.size());
        for (int i = 0; i < retained; i++) {
            pages.get(i).setImageUrl(finalUrls.get(i));
        }
        pages.subList(retained, pages.size()).clear();
        for (int i = retained; i < finalUrls.size(); i++) {
            pages.add(Page.builder().chapter(chapter).pageNumber(i + 1).imageUrl(finalUrls.get(i)).build());
        }

        existing.removeAll(finalUrls);
        if (!existing.isEmpty()) storageService.deleteReplacedAfterCommit(existing, prefix);
    }
}
