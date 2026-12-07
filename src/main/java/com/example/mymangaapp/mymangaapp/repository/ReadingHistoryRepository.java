package com.example.mymangaapp.mymangaapp.repository;

import com.example.mymangaapp.mymangaapp.dto.chapter.response.ReadingHistoryResponse;
import com.example.mymangaapp.mymangaapp.entity.ReadingHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ReadingHistoryRepository extends JpaRepository<ReadingHistory, String> {

    @Modifying
    @Query(value = """
            INSERT INTO reading_history (id, user_id, manga_id, last_chapter_id, last_read_at, created_at, updated_at)
            VALUES (:id, :userId, :mangaId, :chapterId, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            ON DUPLICATE KEY UPDATE last_chapter_id = :chapterId,
                last_read_at = UTC_TIMESTAMP(6), updated_at = UTC_TIMESTAMP(6)
    """, nativeQuery = true)
    void saveProgress(String id, String userId, String mangaId, String chapterId);

    @Modifying
    @Query("DELETE FROM ReadingHistory h WHERE h.user.id = :userId")
    void removeAllForUser(String userId);

    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.chapter.response.ReadingHistoryResponse(
                m.id, m.name, m.slug, m.coverImageUrl, m.authorsName, m.status, m.description, m.createdAt,
                c.id, c.chapterIndex, h.lastReadAt)
            FROM ReadingHistory h JOIN h.manga m JOIN h.lastChapter c
            WHERE h.user.id = :userId
    """)
    Page<ReadingHistoryResponse> findProgress(String userId, Pageable pageable);
}
