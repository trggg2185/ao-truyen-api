package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.constant.RoleConstants;
import com.example.mymangaapp.mymangaapp.constant.SequenceCounterConstants;
import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.dto.transgroup.request.TransGroupUpdateRequest;
import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupOfUserResponse;
import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupResponse;
import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupSummaryResponse;
import com.example.mymangaapp.mymangaapp.entity.*;
import com.example.mymangaapp.mymangaapp.enums.GroupCreationRequestStatus;
import com.example.mymangaapp.mymangaapp.enums.GroupJoinRequestStatus;
import com.example.mymangaapp.mymangaapp.enums.MyGroupStatus;
import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.event.NotificationEvent;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.mapper.TransGroupMapper;
import com.example.mymangaapp.mymangaapp.repository.*;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import com.example.mymangaapp.mymangaapp.security.service.CustomUserDetailsService;
import com.example.mymangaapp.mymangaapp.service.storage.StorageService;
import com.example.mymangaapp.mymangaapp.utils.PaginationUtils;
import com.example.mymangaapp.mymangaapp.utils.SlugUtils;
import com.example.mymangaapp.mymangaapp.utils.StorageKeysUtils;
import com.example.mymangaapp.mymangaapp.utils.UUIDUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.lang.NonNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service @Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional(readOnly = true)
public class TransGroupService {

    UserRepository userRepository;
    TransGroupRepository transGroupRepository;
    RoleRepository roleRepository;
    GroupCreationRequestRepository groupCreationRequestRepository;
    GroupJoinRequestRepository groupJoinRequestRepository;
    MangaRepository mangaRepository;

    TransGroupMapper transGroupMapper;

    StorageService storageService;
    SequenceCounterService sequenceCounterService;
    CustomUserDetailsService authUsers;
    ApplicationEventPublisher eventPublisher;
    TransactionTemplate transactions;

    @Transactional
    public TransGroup createTransGroup(GroupCreationRequest groupCreationRequest) {
        User creator = groupCreationRequest.getCreator();

        Role translatorRole = roleRepository
                .findById(RoleConstants.TRANSLATOR)
                .orElseThrow(() -> new AppException(ResponseCode.ROLE_NOT_FOUND));

        if (!userRepository.hasRole(creator.getId(), RoleConstants.ADMIN)) {
            creator.getRoles().add(translatorRole);
        }
        authUsers.evict(creator.getId());

        long sequence = sequenceCounterService.next(SequenceCounterConstants.TRANSGROUP);
        TransGroup transGroup = TransGroup.builder()
                .name(groupCreationRequest.getGroupName())
                .description(groupCreationRequest.getDescription())
                .leader(creator)
                .slug(groupSlug(groupCreationRequest.getGroupName(), sequence, null))
                .sequenceNumber(sequence)
                .build();

        return transGroupRepository.save(transGroup);
    }

    // ------------------------------------chức năng cho user đã đăng nhập ----------------------------------//

    // Lấy nhóm dịch mà user đang tham gia bằng DTO-based Projection (không load Entity User hay TransGroup)
    public TransGroupOfUserResponse getMyGroup() {
        String currentUserId = SecurityUtils.getCurrentUserId();

        // 1. Check user đang là MEMBER của nhóm APPROVED nào không (chỉ SELECT 4 cột id, name, slug, avatar)
        Optional<TransGroupSummaryResponse> memberGroupOpt = transGroupRepository
                .findMemberGroupSummary(currentUserId, TransGroupStatus.APPROVED);
        if (memberGroupOpt.isPresent()) {
            return TransGroupOfUserResponse.builder()
                    .transGroup(memberGroupOpt.get())
                    .status(MyGroupStatus.MEMBER)
                    .build();
        }

        // 2. Check user có đang làm LEADER của nhóm APPROVED nào không
        Optional<TransGroupSummaryResponse> leaderGroupOpt = transGroupRepository
                .findSummaryByLeaderIdAndStatus(currentUserId, TransGroupStatus.APPROVED);
        if (leaderGroupOpt.isPresent()) {
            return TransGroupOfUserResponse.builder()
                    .transGroup(leaderGroupOpt.get())
                    .status(MyGroupStatus.LEADER)
                    .build();
        }

        // 3. Check user có đang gửi yêu cầu tạo nhóm hoặc tham gia nhóm chờ duyệt không
        if (groupCreationRequestRepository.existsByCreatorIdAndStatus(currentUserId, GroupCreationRequestStatus.PENDING) ||
            groupJoinRequestRepository.existsByUserIdAndStatus(currentUserId, GroupJoinRequestStatus.PENDING)
        ) {
            return TransGroupOfUserResponse.builder()
                    .status(MyGroupStatus.PENDING_REQUEST)
                    .build();
        }

        return TransGroupOfUserResponse.builder()
                .status(MyGroupStatus.NONE)
                .build();
    }

    // ----------------------------------- chức năng public (cho khách) -----------------------------------//

    // Lấy tất cả nhóm dịch đã được chấp thuận bằng DTO-based Projection (hỗ trợ tìm kiếm theo tên/slug)
    public PaginatedResponse<TransGroupSummaryResponse> getGroups(
            int page, int size,
            @NonNull String sortBy,
            String keyword
    ) {
        Pageable pageable = PaginationUtils.createPageable(page, size, sortBy, "createdAt", "updatedAt", "name");

        String pattern = null;
        if (keyword != null && !keyword.isBlank()) {
            String escaped = keyword.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_");
            pattern = "%" + escaped + "%";
        }

        Page<TransGroupSummaryResponse> dtoPage = transGroupRepository
                .findSummaries(TransGroupStatus.APPROVED, pattern, pageable);

        return PaginatedResponse.of(dtoPage);
    }

    /*
     * Xem chi tiết trang cá nhân của 1 nhóm dịch (GET /transgroups/{idOrSlug}).
     * - Đã xoá TransGroupDetailsResponse dư thừa và thay bằng TransGroupResponse (có đầy đủ cả avatar).
     * - Không còn query toàn bộ translatedMangas không phân trang ở đây nữa (tránh tràn bộ nhớ khi nhóm
     *   dịch hàng trăm bộ truyện); frontend lấy danh sách truyện của nhóm qua endpoint phân trang riêng:
     *   GET /transgroups/{groupId}/mangas.
     */
    public TransGroupResponse getGroupByIdOrSlug(@NonNull String idOrSlug) {
        TransGroup transGroup = UUIDUtils.isUuid(idOrSlug)
                ? transGroupRepository
                        .findWithDetailsById(idOrSlug)
                        .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND))
                : transGroupRepository
                        .findWithDetailsBySlug(idOrSlug)
                        .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));

        if (transGroup.getStatus() != TransGroupStatus.APPROVED) {
            throw new AppException(ResponseCode.TRANSGROUP_NOT_FOUND);
        }
        return transGroupMapper.toTransGroupResponse(transGroup);
    }

    // -------------------------------- chức năng của admin -------------------------------- //

    // Lấy danh sách nhóm dịch cho admin bằng DTO-based Projection (hỗ trợ lọc status)
    public PaginatedResponse<TransGroupSummaryResponse> getGroups(
            TransGroupStatus status, int page,
            int size, @NonNull String sortBy
    ) {
        Pageable pageable = PaginationUtils.createPageable(page, size, sortBy, "createdAt", "updatedAt", "name");

        Page<TransGroupSummaryResponse> dtoPage = transGroupRepository
                .findSummaries(status, null, pageable);

        return PaginatedResponse.of(dtoPage);
    }

    // ------------------------ chức năng dành cho leader nhóm dịch hoặc admin ------------------------ //

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void softDeleteGroupById(@NonNull String id) {
        TransGroup transGroup = transGroupRepository
                .findByIdForUpdate(id)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));

        if (transGroup.getStatus().equals(TransGroupStatus.DELETED)) {
            throw new AppException(ResponseCode.TRANSGROUP_ALREADY_DELETED);
        }

        boolean isAdmin = SecurityUtils.isAdmin();
        boolean isLeader = SecurityUtils.getCurrentUserId().equals(transGroup.getLeader().getId());

        if (!isAdmin && !isLeader) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        // Thứ tự khoá thống nhất toàn hệ thống: trans_group -> user (sorted) -> manga (sorted) để tránh AB-BA deadlock
        String leaderId = transGroup.getLeader().getId();
        List<String> memberIds = userRepository.findMemberIds(id);
        Set<String> userIdsToLock = new HashSet<>(memberIds);
        userIdsToLock.add(leaderId);
        List<User> lockedUsers = userRepository.lockAllById(userIdsToLock);
        User leader = lockedUsers.stream()
                .filter(u -> u.getId().equals(leaderId))
                .findFirst()
                .orElseThrow(() -> new AppException(ResponseCode.USER_NOT_FOUND));

        List<String> mangaIds = mangaRepository.findIdsByGroup(id);
        if (!mangaIds.isEmpty()) mangaRepository.lockAllById(mangaIds);

        List<String> orphanMangaIds = mangaRepository
                .findMangaIdsWhereGroupIsLastActive(id, TransGroupStatus.APPROVED);

        if (!orphanMangaIds.isEmpty()) {
            if (!isAdmin) throw new AppException(ResponseCode.TRANSGROUP_IS_THE_LAST_GROUP_OF_MANGA);

            log.warn("Admin xoá nhóm {} làm {} truyện không còn nhóm nào dịch: {}",
                    id,
                    orphanMangaIds.size(),
                    orphanMangaIds);
        }

        transGroup.setStatus(TransGroupStatus.DELETED);
        userRepository.removeTranslatorRoleFromMembers(id);
        userRepository.clearTransGroupFromMembers(id);
        groupJoinRequestRepository.deletePendingByGroupId(id);

        leader.getRoles().removeIf(role -> RoleConstants.TRANSLATOR.equals(role.getName()));
        authUsers.evict(leader.getId());
        memberIds.forEach(authUsers::evict);

        Set<String> recipients = new HashSet<>(memberIds);
        recipients.add(leader.getId());
        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_DELETED)
                .actorId(SecurityUtils.getCurrentUserId())
                .title("Nhóm dịch đã bị xóa")
                .message("Nhóm dịch \"" + transGroup.getName() + "\" đã ngừng hoạt động.")
                .targetUrl("/groups")
                .directRecipientIds(recipients)
                .build());
    }

    @PreAuthorize("@groupSec.isGroupLeaderOrAdmin(#id)")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TransGroupResponse updateGroupById(@NonNull String id, @NonNull TransGroupUpdateRequest request) {
        if (!transGroupRepository.existsByIdAndStatus(id, TransGroupStatus.APPROVED)) {
            if (!transGroupRepository.existsById(id)) {
                throw new AppException(ResponseCode.TRANSGROUP_NOT_FOUND);
            }
            throw new AppException(ResponseCode.TRANSGROUP_ALREADY_DELETED);
        }

        String avatarPrefix = StorageKeysUtils.groupAvatarPrefix(id);
        String coverPrefix = StorageKeysUtils.groupCoverPrefix(id);
        String uploadedAvatar = null;
        String uploadedCover = null;
        try {
            if (request.getAvatarFile() != null && !request.getAvatarFile().isEmpty()) {
                uploadedAvatar = storageService.uploadGroupAvatar(id, request.getAvatarFile());
            }
            if (request.getCoverFile() != null && !request.getCoverFile().isEmpty()) {
                uploadedCover = storageService.uploadGroupCover(id, request.getCoverFile());
            }
        } catch (RuntimeException ex) {
            if (uploadedAvatar != null) storageService.deleteUrlsAsync(List.of(uploadedAvatar), avatarPrefix);
            throw ex;
        }

        final String newAvatarUrl = uploadedAvatar;
        final String newCoverUrl = uploadedCover;
        try {
            return transactions.execute(status -> {
                TransGroup transGroup = transGroupRepository
                        .findByIdForUpdate(id)
                        .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));

                if (!transGroup.getStatus().equals(TransGroupStatus.APPROVED)) {
                    throw new AppException(ResponseCode.TRANSGROUP_ALREADY_DELETED);
                }

                if (!SecurityUtils.isAdmin() && !transGroup.getLeader().getId().equals(SecurityUtils.getCurrentUserId())) {
                    throw new AppException(ResponseCode.UNAUTHORIZED);
                }

                if (request.getName() != null && !request.getName().equals(transGroup.getName())) {
                    transGroup.setSlug(groupSlug(request.getName(), transGroup.getSequenceNumber(), id));
                }
                String oldAvatar = transGroup.getAvatar();
                String oldCover = transGroup.getCoverImageUrl();
                transGroupMapper.updateTransGroupFromRequest(transGroup, request);

                if (newAvatarUrl != null) {
                    storageService.deleteReplacedAfterCommit(oldAvatar, avatarPrefix);
                    transGroup.setAvatar(newAvatarUrl);
                }
                if (newCoverUrl != null) {
                    storageService.deleteReplacedAfterCommit(oldCover, coverPrefix);
                    transGroup.setCoverImageUrl(newCoverUrl);
                }

                return transGroupMapper.toTransGroupResponse(transGroupRepository.save(transGroup));
            });
        } catch (RuntimeException ex) {
            if (newAvatarUrl != null) storageService.deleteUrlsAsync(List.of(newAvatarUrl), avatarPrefix);
            if (newCoverUrl != null) storageService.deleteUrlsAsync(List.of(newCoverUrl), coverPrefix);
            throw ex;
        }
    }

    private String groupSlug(String name, long sequence, String groupId) {
        String slug = SlugUtils.generateSlug(name, sequence, 100);
        if (!transGroupRepository.isSlugTaken(slug, groupId)) return slug;
        // Historical slugs generated without a sequence can already end with this number.
        String shortened = SlugUtils.generateSlug(name, sequence, 99);
        int suffix = shortened.lastIndexOf('-');
        return shortened.substring(0, suffix) + "-" + shortened.substring(suffix);
    }
}
