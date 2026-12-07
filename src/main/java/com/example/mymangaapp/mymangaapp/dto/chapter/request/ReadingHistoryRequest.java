package com.example.mymangaapp.mymangaapp.dto.chapter.request;

import jakarta.validation.constraints.NotBlank;

public record ReadingHistoryRequest(@NotBlank(message = "FIELD_VALUE_INVALID") String chapterId) {}
