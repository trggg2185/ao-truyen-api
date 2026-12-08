package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.constant.RoleConstants;
import com.example.mymangaapp.mymangaapp.dto.transgroup.request.TransferLeadershipRequest;
import com.example.mymangaapp.mymangaapp.entity.Role;
import com.example.mymangaapp.mymangaapp.entity.TransGroup;
import com.example.mymangaapp.mymangaapp.entity.User;
import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.event.NotificationEvent;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.RoleRepository;
import com.example.mymangaapp.mymangaapp.repository.TransGroupRepository;
import com.example.mymangaapp.mymangaapp.repository.UserRepository;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import com.example.mymangaapp.mymangaapp.security.service.CustomUserDetailsService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Service @Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
// Quản lý sub resource là members của transgroup
public class TransGroupMemberService {

    TransGroupRepository transGroupRepository;
    UserRepository userRepository;
    RoleRepository roleRepository;
    CustomUserDetailsService authUsers;
    ApplicationEventPublisher eventPublisher;

    @Transactional
    @PreAuthorize("@groupSec.isGroupLeader(#groupId)") // user hiện tại phải là leader nhóm này
    public void kickMember(String groupId, String memberId) {

        TransGroup transGroup = transGroupRepository
                .findByIdForUpdate(groupId)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));

        if (transGroup.getStatus() != TransGroupStatus.APPROVED
                || !transGroup.getLeader().getId().equals(SecurityUtils.getCurrentUserId())) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        User member = userRepository
                .findByIdForUpdate(memberId)
                .orElseThrow(() -> new AppException(ResponseCode.USER_NOT_FOUND));

        // check user bị kick phải là member nhóm này
        if (member.getTransGroup() == null || !member.getTransGroup().getId().equals(groupId)) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        // Xoá member khỏi group
        transGroup.getMembers().remove(member);
        // set group ở user null
        member.setTransGroup(null);

        Role translatorRole = roleRepository
                .findById(RoleConstants.TRANSLATOR)
                .orElseThrow(() -> new AppException(ResponseCode.ROLE_NOT_FOUND));

        member.getRoles().remove(translatorRole);

        authUsers.evict(memberId);

        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_MEMBER_KICKED)
                .actorId(SecurityUtils.getCurrentUserId())
                .title("Bạn đã bị mời khỏi nhóm dịch")
                .message("Bạn không còn là thành viên của nhóm \"" + transGroup.getName() + "\".")
                .targetUrl("/groups")
                .directRecipientIds(Set.of(memberId))
                .build());
    }

    // Leader nhóm chuyển quyền leader cho 1 thành viên trong nhóm đó
    // leader sẽ hạ cấp xuống thành viên
    @Transactional
    public void transferLeadership(String groupId, TransferLeadershipRequest request) {

        TransGroup transGroup = transGroupRepository
                .findByIdForUpdate(groupId)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));

        User oldLeader = userRepository.findByIdForUpdate(transGroup.getLeader().getId())
                .orElseThrow(() -> new AppException(ResponseCode.USER_NOT_FOUND));
        boolean isLeader = oldLeader.getId().equals(SecurityUtils.getCurrentUserId());
        if (!isLeader && !SecurityUtils.isAdmin()) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        if (!transGroup.getStatus().equals(TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.TRANSGROUP_NOT_APPROVED);
        }

        User newLeader = userRepository
                .findByIdForUpdate(request.getNewLeaderId())
                .orElseThrow(() -> new AppException(ResponseCode.USER_NOT_FOUND));
        boolean isMember = newLeader.getTransGroup() != null &&
                newLeader.getTransGroup().getId().equals(transGroup.getId());
        if (!isMember) {
            throw new AppException(ResponseCode.USER_NOT_IN_GROUP);
        }
        if (!newLeader.getStatus().equals(UserStatus.ACTIVE)) {
            throw new AppException(ResponseCode.USER_BANNED);
        }

        // chuyển old leader xuống làm member
        oldLeader.setTransGroup(transGroup);
        // add old leader vào ds thành viên
        transGroup.getMembers().add(oldLeader);
        // remove new leader khỏi ds thành viên
        transGroup.getMembers().remove(newLeader);
        // set leader mới của group
        transGroup.setLeader(newLeader);
        newLeader.setTransGroup(null);

        String actorId = SecurityUtils.getCurrentUserId();
        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.GROUP_LEADERSHIP_TRANSFERRED)
                .actorId(actorId)
                .title("Chuyển quyền trưởng nhóm")
                .message("Quyền trưởng nhóm \"" + transGroup.getName() + "\" đã được chuyển cho "
                        + (newLeader.getDisplayName() != null && !newLeader.getDisplayName().isBlank()
                        ? newLeader.getDisplayName() : newLeader.getUsername()) + ".")
                .targetUrl("/groups/" + transGroup.getSlug())
                .directRecipientIds(Set.of(newLeader.getId(), oldLeader.getId()))
                .build());
    }

}
