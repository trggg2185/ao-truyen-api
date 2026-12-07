package com.example.mymangaapp.mymangaapp.dto.chapter.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class ChapterUpdateRequest {
    @Positive(message = "CHAPTER_INDEX_POSITIVE")
    private Integer chapterIndex;

    @Size(max = 200, message = "CHAPTER_TITLE_INVALID")
    private String title;

    @Size(min = 1, max = 150, message = "PAGE_URLS_SIZE_INVALID")
    private List<@NotBlank(message = "FILE_INVALID") String> pageUrls;
}
