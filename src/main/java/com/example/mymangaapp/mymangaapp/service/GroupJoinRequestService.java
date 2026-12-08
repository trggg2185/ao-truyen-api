package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.constant.RoleConstants;
import com.example.mymangaapp.mymangaapp.dto.groupjoin.response.JoinRequestResponse;
import com.example.mymangaapp.mymangaapp.entity.GroupJoinRequest;
import com.example.mymangaapp.mymangaapp.entity.Role;
import com.example.mymangaapp.mymangaapp.entity.TransGroup;
import com.example.mymangaapp.mymangaapp.entity.User;
import com.example.mymangaapp.mymangaapp.enums.GroupJoinRequestStatus;
import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.event.NotificationEvent;
import com.example.mymangaapp.mymangaapp.security.service.CustomUserDetailsService;
import org.springframework.transaction.annotation.Isolation;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.mapper.GroupJoinRequestMapper;
import com.example.mymangaapp.mymangaapp.repository.GroupJoinRequestRepository;
import com.example.mymangaapp.mymangaapp.repository.RoleRepository;
import com.example.mymangaapp.mymangaapp.repository.TransGroupRepository;
import com.example.mymangaapp.mymangaapp.repository.UserRepository;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.lang.NonNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional(readOnly = true)
public class GroupJoinRequestService {

    RoleRepository roleRepository;
    CustomUserDetailsService authUsers;
    UserRepository userRepository;
    TransGroupRepository transGroupRepository;
    GroupJoinRequestRepository groupJoinRequestRepository;
    GroupJoinRequestMapper groupJoinRequestMapper;
    ApplicationEventPublisher eventPublisher;

    // ---------------------------------------chức năng cho user đã đăng nhập ---------------------------------------//

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JoinRequestResponse requestJoinGroup(@NonNull String groupId) {
        String currentUserId = SecurityUtils.getCurrentUserId();

        TransGroup transGroup = lockApprovedGroup(groupId);
        User user = lockUser(currentUserId);
        requireActive(user);

        if (groupJoinRequestRepository.existsByTransGroupIdAndUserIdAndStatus(groupId, user.getId(), GroupJoinRequestStatus.PENDING)) {
            throw new AppException(ResponseCode.TRANSGROUP_JOIN_REQUEST_ALREADY_EXISTED);
        }

        if (user.getTransGroup() != null || transGroupRepository.existsByLeaderIdAndStatus(user.getId(), TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.USER_ALREADY_IN_GROUP);
        }

        GroupJoinRequest groupJoinRequest = GroupJoinRequest
                .builder()
                .transGroup(transGroup)
                .user(user)
                .build();

        GroupJoinRequest saved = groupJoinRequestRepository.save(groupJoinRequest);
        String displayName = user.getDisplayName() != null && !user.getDisplayName().isBlank()
                ? user.getDisplayName() : user.getUsername();
        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_JOIN_REQUESTED)
                .actorId(user.getId())
                .title("Yêu cầu gia nhập nhóm mới")
                .message(displayName + " muốn tham gia nhóm \"" + transGroup.getName() + "\".")
                .targetUrl("/groups/" + transGroup.getSlug())
                .directRecipientIds(Set.of(transGroup.getLeader().getId()))
                .build());

        return groupJoinRequestMapper.toJoinRequestResponse(saved);
    }

    // Lấy danh sách yêu cầu gia nhập nhóm của chính user hiện tại bằng DTO-based Projection
    public List<JoinRequestResponse> getMyJoinRequests(GroupJoinRequestStatus status) {
        String currentUserId = SecurityUtils.getCurrentUserId();
        return groupJoinRequestRepository.findResponses(currentUserId, null, status);
    }

    // ---------------------------------------chức năng cho leader nhóm dịch ---------------------------------------//

    // Lấy danh sách yêu cầu xin vào nhóm (leader only) bằng DTO-based Projection
    @PreAuthorize("@groupSec.isGroupLeader(#groupId)")
    public List<JoinRequestResponse> getJoinRequests(GroupJoinRequestStatus status, @NonNull String groupId) {
        return groupJoinRequestRepository.findResponses(null, groupId, status);
    }

    @PreAuthorize("@groupSec.isGroupLeader(#groupId)")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JoinRequestResponse approveJoinGroup(@NonNull String groupId, @NonNull String requestId) {
        TransGroup group = lockApprovedGroup(groupId);
        GroupJoinRequest request = lockPendingRequest(group, requestId);
        User user = request.getUser();
        requireActive(user);

        if (user.getTransGroup() != null
                || transGroupRepository.existsByLeaderIdAndStatus(user.getId(), TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.USER_ALREADY_IN_GROUP);
        }

        Role translator = roleRepository.findById(RoleConstants.TRANSLATOR)
                .orElseThrow(() -> new AppException(ResponseCode.ROLE_NOT_FOUND));
        user.setTransGroup(group);
        user.getRoles().add(translator);
        authUsers.evict(user.getId());

        var previousApproval = groupJoinRequestRepository.findByTransGroupIdAndUserIdAndStatus(
                groupId, user.getId(), GroupJoinRequestStatus.APPROVED);
        if (previousApproval.isEmpty()) {
            request.setStatus(GroupJoinRequestStatus.APPROVED);
        }
        groupJoinRequestRepository.deletePendingByUserId(user.getId());

        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_JOIN_APPROVED)
                .actorId(SecurityUtils.getCurrentUserId())
                .title("Đã được duyệt vào nhóm dịch")
                .message("Bạn đã trở thành thành viên của nhóm \"" + group.getName() + "\".")
                .targetUrl("/groups/" + group.getSlug())
                .directRecipientIds(Set.of(user.getId()))
                .build());

        return groupJoinRequestMapper.toJoinRequestResponse(previousApproval.orElse(request));
    }

    @PreAuthorize("@groupSec.isGroupLeader(#groupId)")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JoinRequestResponse rejectJoinGroup(@NonNull String groupId, @NonNull String requestId) {
        TransGroup group = lockApprovedGroup(groupId);
        GroupJoinRequest request = lockPendingRequest(group, requestId);
        groupJoinRequestRepository.findByTransGroupIdAndUserIdAndStatus(
                groupId, request.getUser().getId(), GroupJoinRequestStatus.REJECTED)
                .ifPresent(previous -> {
                    groupJoinRequestRepository.delete(previous);
                    groupJoinRequestRepository.flush();
                });

        request.setStatus(GroupJoinRequestStatus.REJECTED);

        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_JOIN_REJECTED)
                .actorId(SecurityUtils.getCurrentUserId())
                .title("Yêu cầu gia nhập nhóm bị từ chối")
                .message("Yêu cầu tham gia nhóm \"" + group.getName() + "\" đã bị từ chối.")
                .targetUrl("/my/join-requests")
                .directRecipientIds(Set.of(request.getUser().getId()))
                .build());

        return groupJoinRequestMapper.toJoinRequestResponse(request);
    }

    private TransGroup lockApprovedGroup(String groupId) {
        TransGroup group = transGroupRepository.findByIdForUpdate(groupId)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));
        if (group.getStatus() != TransGroupStatus.APPROVED) {
            throw new AppException(ResponseCode.TRANSGROUP_ALREADY_DELETED);
        }
        return group;
    }

    private GroupJoinRequest lockPendingRequest(TransGroup group, String requestId) {
        if (!group.getLeader().getId().equals(SecurityUtils.getCurrentUserId())) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }
        String userId = groupJoinRequestRepository.findApplicantId(requestId, group.getId())
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_JOIN_REQUEST_NOT_FOUND));
        lockUser(userId);
        GroupJoinRequest request = groupJoinRequestRepository.findWithDetailsById(requestId)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_JOIN_REQUEST_NOT_FOUND));
        if (request.getStatus() != GroupJoinRequestStatus.PENDING) {
            throw new AppException(ResponseCode.TRANSGROUP_JOIN_REQUEST_STATUS_INVALID);
        }
        return request;
    }

    private User lockUser(String userId) {
        return userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new AppException(ResponseCode.USER_NOT_FOUND));
    }

    private void requireActive(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new AppException(ResponseCode.USER_BANNED);
        }
    }
}
