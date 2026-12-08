package com.example.mymangaapp.mymangaapp.service.notification;

import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationResponse;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.NotificationRepository;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import com.example.mymangaapp.mymangaapp.utils.PaginationUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional(readOnly = true)
public class NotificationService {

    NotificationRepository notificationRepository;

    public PaginatedResponse<NotificationResponse> getMyNotifications(int page, int size, boolean unreadOnly) {
        String userId = SecurityUtils.getCurrentUserId();
        Pageable pageable = PaginationUtils.createPageable(page, size, null, "createdAt");
        return PaginatedResponse.of(notificationRepository.findByRecipient(userId, unreadOnly, pageable));
    }

    public long getUnreadCount() {
        return notificationRepository.countByRecipientIdAndReadFalse(SecurityUtils.getCurrentUserId());
    }

    @Transactional
    public void markAsRead(String id) {
        int updated = notificationRepository.markAsRead(id, SecurityUtils.getCurrentUserId(), Instant.now());
        if (updated == 0) {
            throw new AppException(ResponseCode.NOTIFICATION_NOT_FOUND);
        }
    }

    @Transactional
    public void markAllAsRead() {
        notificationRepository.markAllAsRead(SecurityUtils.getCurrentUserId(), Instant.now());
    }

    @Transactional
    public void delete(String id) {
        int deleted = notificationRepository.deleteByIdAndRecipientId(id, SecurityUtils.getCurrentUserId());
        if (deleted == 0) {
            throw new AppException(ResponseCode.NOTIFICATION_NOT_FOUND);
        }
    }

    @Transactional
    public void deleteAllRead() {
        notificationRepository.deleteAllReadByRecipientId(SecurityUtils.getCurrentUserId());
    }

    @Transactional
    public int deleteBatchOlderThan(Instant cutoff, int batchSize) {
        return notificationRepository.deleteBatchOlderThan(cutoff, batchSize);
    }
}
