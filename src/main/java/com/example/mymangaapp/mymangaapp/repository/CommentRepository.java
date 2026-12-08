package com.example.mymangaapp.mymangaapp.repository;

import com.example.mymangaapp.mymangaapp.dto.comment.response.CommentResponse;
import com.example.mymangaapp.mymangaapp.entity.Comment;
import com.example.mymangaapp.mymangaapp.repository.projection.CommentReplyCountProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CommentRepository extends JpaRepository<Comment, String> {

    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.comment.response.CommentResponse(
                c.id, c.manga.id, c.content, c.edited, c.createdAt, c.updatedAt,
                u.id, u.username, u.displayName, u.avatar, u.status
            )
            FROM Comment c
            JOIN c.user u
            WHERE c.manga.id = :mangaId
              AND c.chapter IS NULL
              AND c.parentComment IS NULL
    """)
    Page<CommentResponse> findMangaRootComments(@Param("mangaId") String mangaId, Pageable pageable);

    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.comment.response.CommentResponse(
                c.id, c.manga.id, c.chapter.id, c.content, c.edited, c.createdAt, c.updatedAt,
                u.id, u.username, u.displayName, u.avatar, u.status
            )
            FROM Comment c
            JOIN c.user u
            WHERE c.manga.id = :mangaId
              AND c.chapter.id = :chapterId
              AND c.parentComment IS NULL
    """)
    Page<CommentResponse> findChapterRootComments(
            @Param("mangaId") String mangaId,
            @Param("chapterId") String chapterId,
            Pageable pageable
    );

    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.comment.response.CommentResponse(
                c.id, c.manga.id, ch.id, c.parentComment.id,
                c.content, c.edited, c.createdAt, c.updatedAt,
                u.id, u.username, u.displayName, u.avatar, u.status,
                r.id, r.username, r.displayName, r.avatar, r.status
            )
            FROM Comment c
            JOIN c.user u
            LEFT JOIN c.chapter ch
            LEFT JOIN c.replyToUser r
            WHERE c.parentComment.id = :parentCommentId
    """)
    Page<CommentResponse> findReplies(@Param("parentCommentId") String parentCommentId, Pageable pageable);

    @Query("""
            SELECT c.parentComment.id AS parentId, COUNT(c.id) AS replyCount
            FROM Comment c
            WHERE c.parentComment.id IN :parentIds
            GROUP BY c.parentComment.id
    """)
    List<CommentReplyCountProjection> countRepliesByParentIds(@Param("parentIds") Collection<String> parentIds);

    long countByParentCommentId(String parentCommentId);

    @EntityGraph(attributePaths = {"user", "manga", "chapter", "parentComment", "parentComment.user", "replyToUser"})
    Optional<Comment> findWithRelationsById(String id);
}
