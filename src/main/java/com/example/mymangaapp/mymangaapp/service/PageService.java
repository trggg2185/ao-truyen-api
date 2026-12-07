package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.dto.chapter.response.PageResponse;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.ChapterRepository;
import com.example.mymangaapp.mymangaapp.repository.PageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PageService {

    private final PageRepository pageRepository;
    private final ChapterRepository chapterRepository;

    @Transactional(readOnly = true)
    public List<PageResponse> getAllPagesByChapterId(String chapterId, String sortBy) {
        String field = "createdAt".equals(sortBy) || "updatedAt".equals(sortBy) ? sortBy : "pageNumber";
        var pages = pageRepository.findAllResponsesByChapterId(chapterId, Sort.by(Sort.Direction.ASC, field, "id"));
        if (pages.isEmpty() && !chapterRepository.existsById(chapterId)) {
            throw new AppException(ResponseCode.CHAPTER_NOT_FOUND);
        }
        return pages;
    }
}
