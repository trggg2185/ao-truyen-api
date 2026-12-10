package com.example.mymangaapp.mymangaapp.repository;

import com.example.mymangaapp.mymangaapp.dto.manga.response.MangaSummaryResponse;
import com.example.mymangaapp.mymangaapp.entity.Bookmark;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface BookmarkRepository extends JpaRepository<Bookmark, String> {

    @Modifying
    @Query(value = """
            INSERT INTO bookmark (id, user_id, manga_id, created_at, updated_at)
            VALUES (:id, :userId, :mangaId, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            ON DUPLICATE KEY UPDATE updated_at = bookmark.updated_at
    """, nativeQuery = true)
    void add(String id, String userId, String mangaId);

    @Modifying
    @Query("DELETE FROM Bookmark b WHERE b.user.id = :userId AND b.manga.id = :mangaId")
    void remove(String userId, String mangaId);

    @Modifying
    @Query("DELETE FROM Bookmark b WHERE b.user.id = :userId")
    void removeAllForUser(String userId);

    boolean existsByUserIdAndMangaId(String userId, String mangaId);

    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.manga.response.MangaSummaryResponse(
                m.id, m.name, m.slug, m.coverImageUrl, m.authorsName, m.status, m.description, m.createdAt)
            FROM Bookmark b JOIN b.manga m
            WHERE b.user.id = :userId
              AND EXISTS (SELECT 1 FROM Chapter c WHERE c.manga.id = m.id)
    """)
    Page<MangaSummaryResponse> findMangas(String userId, Pageable pageable);

    @Query("""
            SELECT b.user.id
            FROM Bookmark b
            WHERE b.manga.id = :mangaId
              AND b.user.status = com.example.mymangaapp.mymangaapp.enums.UserStatus.ACTIVE
              AND (:afterUserId IS NULL OR b.user.id > :afterUserId)
            ORDER BY b.user.id ASC
    """)
    List<String> findActiveUserIdsByMangaIdAfter(
            @Param("mangaId") String mangaId,
            @Param("afterUserId") String afterUserId,
            Pageable pageable);
}
