package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.entity.Manga;
import com.example.mymangaapp.mymangaapp.entity.TransGroup;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.MangaRepository;
import com.example.mymangaapp.mymangaapp.repository.TransGroupRepository;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class MangaTransGroupService {

    MangaRepository mangaRepository;
    TransGroupRepository transGroupRepository;

    // Chỉ có thể tự mình rời dịch, ko được phép xoá nhóm khác khỏi dịch truyện
    // nhóm dịch này muốn rút, ko dịch truyện này nữa
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @PreAuthorize("@groupSec.isGroupLeader(#groupId)") // chỉ leader mới có thể rời
    public void leave(@NonNull String mangaId, @NonNull String groupId) {

        TransGroup transGroup = transGroupRepository
                .findByIdForUpdate(groupId)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));
        if (transGroup.getStatus() != TransGroupStatus.APPROVED
                || !transGroup.getLeader().getId().equals(SecurityUtils.getCurrentUserId())) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        Manga manga = mangaRepository.findForUpdateById(mangaId)
                .orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND));

        // check có đúng là manga do nhóm này dịch ko
        if (!mangaRepository.isMangaTranslatedByGroup(groupId, mangaId, TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        // đếm số lượng nhóm dịch truyện này vẫn còn hoạt động (APPROVED)
        long numberApprovedGroups = manga.getTransGroups().stream()
                .filter(group -> group.getStatus().equals(TransGroupStatus.APPROVED))
                .count();
        // không cho phép rời khi còn mỗi nhóm đó dịch
        if (numberApprovedGroups <= 1) {
            throw new AppException(ResponseCode.MANGA_MUST_HAVE_GROUP);
        }

        // xoá nhóm đó khỏi dịch truyện này
        manga.getTransGroups().remove(transGroup);

    }

}
