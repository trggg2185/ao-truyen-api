package com.example.mymangaapp.mymangaapp.repository;

import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationResponse;
import com.example.mymangaapp.mymangaapp.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface NotificationRepository extends JpaRepository<Notification, String> {

    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationResponse(
                n.id, n.type, n.title, n.message, n.targetUrl, n.read, n.createdAt,
                a.id, a.username, a.displayName, a.avatar, a.status
            )
            FROM Notification n
            LEFT JOIN n.actor a
            WHERE n.recipient.id = :recipientId
              AND (:unreadOnly = false OR n.read = false)
    """)
    Page<NotificationResponse> findByRecipient(
            @Param("recipientId") String recipientId,
            @Param("unreadOnly") boolean unreadOnly,
            Pageable pageable
    );

    long countByRecipientIdAndReadFalse(String recipientId);

    @Modifying
    @Query("UPDATE Notification n SET n.read = true, n.updatedAt = :now WHERE n.id = :id AND n.recipient.id = :recipientId")
    int markAsRead(@Param("id") String id, @Param("recipientId") String recipientId, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE Notification n SET n.read = true, n.updatedAt = :now WHERE n.recipient.id = :recipientId AND n.read = false")
    int markAllAsRead(@Param("recipientId") String recipientId, @Param("now") Instant now);

    @Modifying
    @Query("DELETE FROM Notification n WHERE n.id = :id AND n.recipient.id = :recipientId")
    int deleteByIdAndRecipientId(@Param("id") String id, @Param("recipientId") String recipientId);

    @Modifying
    @Query("DELETE FROM Notification n WHERE n.recipient.id = :recipientId AND n.read = true")
    int deleteAllReadByRecipientId(@Param("recipientId") String recipientId);

    @Modifying
    @Query("DELETE FROM Notification n WHERE n.recipient.id = :recipientId")
    void deleteAllByRecipientId(@Param("recipientId") String recipientId);

    @Modifying
    @Query(value = "DELETE FROM notification WHERE created_at < :cutoff LIMIT :batchSize", nativeQuery = true)
    int deleteBatchOlderThan(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);
}
