package com.example.mymangaapp.mymangaapp.dto.manga.request;

import com.example.mymangaapp.mymangaapp.enums.MangaStatus;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MangaFilterRequest {
    @Size(max = 200, message = "FIELD_VALUE_INVALID")
    private String keyword;

    private MangaStatus status;

    @Positive(message = "FIELD_VALUE_INVALID")
    private Long categoryId;

    private int page;
    private int size = 24;
    private String sortBy = "createdAt";
}
