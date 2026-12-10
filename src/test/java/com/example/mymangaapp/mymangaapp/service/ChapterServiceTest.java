package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.dto.chapter.request.ChapterUpdateRequest;
import com.example.mymangaapp.mymangaapp.dto.chapter.response.ChapterResponse;
import com.example.mymangaapp.mymangaapp.entity.Chapter;
import com.example.mymangaapp.mymangaapp.entity.Manga;
import com.example.mymangaapp.mymangaapp.entity.Page;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.mapper.ChapterMapper;
import com.example.mymangaapp.mymangaapp.repository.ChapterRepository;
import com.example.mymangaapp.mymangaapp.repository.MangaRepository;
import com.example.mymangaapp.mymangaapp.repository.PageRepository;
import com.example.mymangaapp.mymangaapp.service.storage.StorageCleanup;
import com.example.mymangaapp.mymangaapp.service.storage.StorageService;
import com.example.mymangaapp.mymangaapp.utils.StorageKeysUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChapterServiceTest {

    @Mock ChapterRepository chapters;
    @Mock MangaRepository mangas;
    @Mock PageRepository pageRepository;
    @Mock ChapterMapper mapper;
    @Mock PageService pages;
    @Mock StorageService storage;
    @Mock StorageCleanup cleanup;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock TransactionTemplate transactions;

    private ChapterService service;
    private Manga manga;
    private Chapter chapter;

    @BeforeEach
    void setUp() {
        service = new ChapterService(
                chapters, mangas, pageRepository, mapper, pages, storage, cleanup, eventPublisher, transactions);
        manga = Manga.builder().id("manga").build();
        chapter = Chapter.builder().id("chapter").manga(manga).chapterIndex(4).build();
        lenient().when(chapters.findResponse("chapter", "manga"))
                .thenReturn(Optional.of(ChapterResponse.builder().id("chapter").chapterIndex(4).build()));
        lenient().when(transactions.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void preservesExistingImagesOnReorderAndCleansOnlyRemovedImages() {
        String prefix = StorageKeysUtils.chapterPrefix("manga", "chapter");
        Page first = Page.builder().imageUrl(prefix + "old.webp").pageNumber(1).build();
        Page second = Page.builder().imageUrl(prefix + "keep.webp").pageNumber(2).build();
        chapter.getPages().addAll(List.of(first, second));
        when(pageRepository.findImageUrlsByChapterId("chapter"))
                .thenReturn(List.of(first.getImageUrl(), second.getImageUrl()));
        when(mangas.findForUpdateById("manga")).thenReturn(Optional.of(manga));
        when(chapters.findByIdAndMangaId("chapter", "manga")).thenReturn(Optional.of(chapter));
        when(storage.promoteTmpFiles(eq(List.of("tmp/new.webp")), anyList()))
                .thenReturn(List.of(prefix + "new.webp"));
        when(mapper.toChapterResponse(chapter)).thenReturn(ChapterResponse.builder().chapterIndex(4).build());
        when(chapters.findPreviousIds("manga", 4, PageRequest.of(0, 1))).thenReturn(List.of("previous"));
        when(chapters.findNextIds("manga", 4, PageRequest.of(0, 1))).thenReturn(List.of("next"));

        var request = new ChapterUpdateRequest();
        request.setPageUrls(List.of(second.getImageUrl(), "tmp/new.webp"));
        ChapterResponse response = service.updateChapter("manga", "chapter", request);

        assertThat(chapter.getPages()).containsExactly(first, second);
        assertThat(chapter.getPages()).extracting(Page::getImageUrl)
                .containsExactly(prefix + "keep.webp", prefix + "new.webp");
        assertThat(response.getPrevChapterId()).isEqualTo("previous");
        assertThat(response.getNextChapterId()).isEqualTo("next");
        verify(storage).deleteReplacedAfterCommit(Set.of(prefix + "old.webp"), prefix);
    }

    @Test
    void rejectsDuplicateIndexBeforePromotingImages() {
        when(chapters.existsByMangaIdAndChapterIndex("manga", 5)).thenReturn(true);
        var request = new ChapterUpdateRequest();
        request.setChapterIndex(5);
        request.setPageUrls(List.of("tmp/new.webp"));

        assertThatThrownBy(() -> service.updateChapter("manga", "chapter", request))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getResponseCode()).isEqualTo(ResponseCode.CHAPTER_INDEX_ALREADY_EXISTED));
        assertThat(chapter.getChapterIndex()).isEqualTo(4);
        verifyNoInteractions(storage);
    }

    @Test
    void blocksPublicListingOfDraftMangaWithZeroChapters() {
        SecurityContextHolder.clearContext();
        when(mangas.existsById("draft-id")).thenReturn(true);
        when(chapters.existsByMangaId("draft-id")).thenReturn(false);

        assertThatThrownBy(() -> service.getAllChaptersByMangaId("draft-id", 0, 20, "chapterIndex"))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getResponseCode()).isEqualTo(ResponseCode.MANGA_NOT_FOUND));
    }
}
