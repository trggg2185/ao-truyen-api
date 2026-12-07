package com.example.mymangaapp.mymangaapp.dto.chapter.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ChapterResponse {

    String id;
    String mangaName;
    Integer chapterIndex;
    String title;
    Long views;
    List<String> pageUrls;
    Instant updatedAt;
    String prevChapterId;
    String nextChapterId;

    public ChapterResponse(String id, String mangaName, Integer chapterIndex, String title, Long views, Instant updatedAt) {
        this.id = id;
        this.mangaName = mangaName;
        this.chapterIndex = chapterIndex;
        this.title = title;
        this.views = views;
        this.updatedAt = updatedAt;
    }

}
