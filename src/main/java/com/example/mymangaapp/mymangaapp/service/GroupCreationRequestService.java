package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.dto.groupcreation.request.CreationRequest;
import com.example.mymangaapp.mymangaapp.dto.groupcreation.response.CreationRequestResponse;
import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupResponse;
import com.example.mymangaapp.mymangaapp.entity.GroupCreationRequest;
import com.example.mymangaapp.mymangaapp.entity.TransGroup;
import com.example.mymangaapp.mymangaapp.entity.User;
import com.example.mymangaapp.mymangaapp.enums.GroupCreationRequestStatus;
import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.event.NotificationEvent;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.mapper.GroupCreationRequestMapper;
import com.example.mymangaapp.mymangaapp.mapper.TransGroupMapper;
import com.example.mymangaapp.mymangaapp.repository.GroupCreationRequestRepository;
import com.example.mymangaapp.mymangaapp.repository.TransGroupRepository;
import com.example.mymangaapp.mymangaapp.repository.UserRepository;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import com.example.mymangaapp.mymangaapp.utils.PaginationUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.repository.GroupJoinRequestRepository;

import java.util.Set;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class GroupCreationRequestService {

    GroupCreationRequestRepository groupCreationRequestRepository;
    TransGroupRepository transGroupRepository;
    UserRepository userRepository;
    GroupJoinRequestRepository groupJoinRequestRepository;
    GroupCreationRequestMapper groupCreationRequestMapper;
    TransGroupMapper transGroupMapper;
    TransGroupService transGroupService;
    ApplicationEventPublisher eventPublisher;

    // -----------------------------chức năng dành cho user đã đăng nhập -------------------------------------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreationRequestResponse requestCreateGroup(@NonNull CreationRequest request) {
        String currentUserId = SecurityUtils.getCurrentUserId();

        User user = lockUser(currentUserId);
        requireEligible(user);

        if (groupCreationRequestRepository.existsByCreatorIdAndStatus(currentUserId, GroupCreationRequestStatus.PENDING)) {
            throw new AppException(ResponseCode.TRANSGROUP_CREATION_REQUEST_ALREADY_EXISTED);
        }

        GroupCreationRequest groupCreationRequest = groupCreationRequestMapper.toGroupCreationRequest(request);
        groupCreationRequest.setCreator(user);

        GroupCreationRequest saved = groupCreationRequestRepository.save(groupCreationRequest);
        String displayName = user.getDisplayName() != null && !user.getDisplayName().isBlank()
                ? user.getDisplayName() : user.getUsername();
        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_CREATION_REQUESTED)
                .actorId(user.getId())
                .title("Yêu cầu tạo nhóm dịch mới")
                .message(displayName + " đã gửi đơn xin lập nhóm \"" + saved.getGroupName() + "\".")
                .targetUrl("/admin/creation-requests")
                .notifyAdmins(true)
                .build());

        return groupCreationRequestMapper.toCreationRequestResponse(saved);
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<CreationRequestResponse> getMyCreationRequests(
            GroupCreationRequestStatus status,
            int page,
            int size,
            @NonNull String sortBy) {

        String currentUserId = SecurityUtils.getCurrentUserId();
        Pageable pageable = PaginationUtils.createPageable(page, size, sortBy, "createdAt", "updatedAt");

        // Dùng DTO-based Projection: truy vấn thẳng ra Page<CreationRequestResponse>, không nạp Entity User
        Page<CreationRequestResponse> dtoPage = groupCreationRequestRepository
                .findResponses(currentUserId, status, pageable);

        return PaginatedResponse.of(dtoPage);
    }

    // ----------------------------------chức năng cho admin ----------------------------------------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransGroupResponse approveCreateGroup(@NonNull String requestId) {
        GroupCreationRequest groupCreationRequest = lockPendingRequest(requestId);

        User creator = groupCreationRequest.getCreator();
        requireEligible(creator);

        User reviewer = userRepository
                .findById(SecurityUtils.getCurrentUserId())
                .orElseThrow(() -> new AppException(ResponseCode.USER_NOT_FOUND));

        groupCreationRequest.setStatus(GroupCreationRequestStatus.APPROVED);

        TransGroup createdGroup = transGroupService.createTransGroup(groupCreationRequest);

        groupCreationRequest.setCreatedGroup(createdGroup);
        groupCreationRequest.setReviewer(reviewer);

        groupJoinRequestRepository.deletePendingByUserId(creator.getId());

        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_CREATION_APPROVED)
                .actorId(reviewer.getId())
                .title("Yêu cầu tạo nhóm đã được duyệt")
                .message("Nhóm dịch \"" + createdGroup.getName() + "\" của bạn đã được phê duyệt.")
                .targetUrl("/groups/" + createdGroup.getSlug())
                .directRecipientIds(Set.of(creator.getId()))
                .build());

        return transGroupMapper.toTransGroupResponse(createdGroup);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreationRequestResponse rejectCreateGroup(@NonNull String requestId) {
        GroupCreationRequest groupCreationRequest = lockPendingRequest(requestId);

        User reviewer = userRepository
                .findById(SecurityUtils.getCurrentUserId())
                .orElseThrow(() -> new AppException(ResponseCode.USER_NOT_FOUND));

        groupCreationRequest.setStatus(GroupCreationRequestStatus.REJECTD);
        groupCreationRequest.setReviewer(reviewer);

        GroupCreationRequest saved = groupCreationRequestRepository.save(groupCreationRequest);
        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_CREATION_REJECTED)
                .actorId(reviewer.getId())
                .title("Yêu cầu tạo nhóm bị từ chối")
                .message("Đơn xin thành lập nhóm \"" + saved.getGroupName() + "\" chưa được phê duyệt.")
                .targetUrl("/my/join-requests")
                .directRecipientIds(Set.of(saved.getCreator().getId()))
                .build());

        return groupCreationRequestMapper.toCreationRequestResponse(saved);
    }

    private User lockUser(String userId) {
        return userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new AppException(ResponseCode.USER_NOT_FOUND));
    }

    private GroupCreationRequest lockPendingRequest(String requestId) {
        String creatorId = groupCreationRequestRepository.findCreatorId(requestId)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_CREATION_REQUEST_NOT_FOUND));
        lockUser(creatorId);
        GroupCreationRequest request = groupCreationRequestRepository.findWithCreatorById(requestId)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_CREATION_REQUEST_NOT_FOUND));
        if (request.getStatus() != GroupCreationRequestStatus.PENDING) {
            throw new AppException(ResponseCode.TRANSGROUP_CREATION_REQUEST_STATUS_INVALID);
        }
        return request;
    }

    private void requireEligible(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new AppException(ResponseCode.USER_BANNED);
        }
        if (user.getTransGroup() != null
                || transGroupRepository.existsByLeaderIdAndStatus(user.getId(), TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.USER_ALREADY_IN_GROUP);
        }
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<CreationRequestResponse> getAllCreationRequests(
            GroupCreationRequestStatus status, int page,
            int size, @NonNull String sortBy
    ) {
        Pageable pageable = PaginationUtils.createPageable(page, size, sortBy, "createdAt", "updatedAt");

        // Truyền creatorId = null để lấy yêu cầu của mọi user, có thể lọc theo status
        Page<CreationRequestResponse> dtoPage = groupCreationRequestRepository
                .findResponses(null, status, pageable);

        return PaginatedResponse.of(dtoPage);
    }

}
