package com.example.mymangaapp.mymangaapp.dto.chapter.response;

import com.example.mymangaapp.mymangaapp.dto.manga.response.MangaSummaryResponse;
import com.example.mymangaapp.mymangaapp.enums.MangaStatus;
import java.time.Instant;

public record ReadingHistoryResponse(MangaSummaryResponse manga, String lastChapterId,
                                     Integer lastChapterIndex, Instant lastReadAt) {

    public ReadingHistoryResponse(String id, String name, String slug, String coverImageUrl, String authorsName,
                                  MangaStatus status, String description, Instant createdAt,
                                  String lastChapterId, Integer lastChapterIndex, Instant lastReadAt) {
        this(new MangaSummaryResponse(id, name, slug, coverImageUrl, authorsName, status, description, createdAt),
                lastChapterId, lastChapterIndex, lastReadAt);
    }
}
