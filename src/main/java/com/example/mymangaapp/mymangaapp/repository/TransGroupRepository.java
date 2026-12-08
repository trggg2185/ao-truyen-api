package com.example.mymangaapp.mymangaapp.repository;

import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupSummaryResponse;
import com.example.mymangaapp.mymangaapp.entity.TransGroup;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.repository.projection.UserGroupProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TransGroupRepository extends JpaRepository<TransGroup, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM TransGroup g WHERE g.id = :id")
    Optional<TransGroup> findByIdForUpdate(String id);

    @Query("SELECT COUNT(g) > 0 FROM TransGroup g WHERE g.slug = :slug AND (:id IS NULL OR g.id <> :id)")
    boolean isSlugTaken(String slug, String id);

    @EntityGraph(attributePaths = { "leader", "members" })
    Optional<TransGroup> findWithDetailsById(String id);

    @EntityGraph(attributePaths = { "leader", "members" })
    Optional<TransGroup> findWithDetailsBySlug(String slug);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM TransGroup g WHERE g.id IN :ids ORDER BY g.id")
    List<TransGroup> lockAllById(Collection<String> ids);

    /*
     * DTO-based Projection cho danh sách nhóm dịch có phân trang (dùng cho cả GET /transgroups
     * và GET /admin/transgroups).
     * Chỉ SELECT đúng 4 cột (id, name, slug, avatar) để tạo TransGroupSummaryResponse,
     * bỏ qua description, coverImageUrl, createdAt, updatedAt, leader_id.
     */
    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupSummaryResponse(
                g.id, g.name, g.slug, g.avatar
            )
            FROM TransGroup g
            WHERE (:status IS NULL OR g.status = :status)
              AND (:keyword IS NULL
                   OR LOWER(g.name) LIKE LOWER(:keyword) ESCAPE '!'
                   OR LOWER(g.slug) LIKE LOWER(:keyword) ESCAPE '!')
    """)
    Page<TransGroupSummaryResponse> findSummaries(
            @Param("status") TransGroupStatus status,
            @Param("keyword") String keyword,
            Pageable pageable);

    @Query("""
            SELECT g.leader.id AS userId, g.id AS groupId, g.name AS groupName, g.slug AS groupSlug, g.avatar AS groupAvatar
            FROM TransGroup g
            WHERE g.leader.id IN :userIds AND g.status = :status
    """)
    List<UserGroupProjection> findLeaderGroupsByUserIds(
            @Param("userIds") Collection<String> userIds,
            @Param("status") TransGroupStatus status);

    @Query("""
            SELECT u.id AS userId, g.id AS groupId, g.name AS groupName, g.slug AS groupSlug, g.avatar AS groupAvatar
            FROM User u
            JOIN u.transGroup g
            WHERE u.id IN :userIds AND g.status = :status
    """)
    List<UserGroupProjection> findMemberGroupsByUserIds(
            @Param("userIds") Collection<String> userIds,
            @Param("status") TransGroupStatus status);

    /*
     * DTO-based Projection: lấy thông tin tóm tắt của nhóm dịch mà user đang tham gia với tư cách MEMBER.
     * Dùng trong getMyGroup() để tránh phải load cả Entity User lẫn Entity TransGroup.
     */
    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupSummaryResponse(
                g.id, g.name, g.slug, g.avatar
            )
            FROM User u
            JOIN u.transGroup g
            WHERE u.id = :userId AND g.status = :status
    """)
    Optional<TransGroupSummaryResponse> findMemberGroupSummary(
            @Param("userId") String userId,
            @Param("status") TransGroupStatus status);

    /*
     * DTO-based Projection: lấy thông tin tóm tắt của nhóm dịch mà user đang làm LEADER.
     * Dùng trong getMyGroup() và getUserProfile().
     */
    @Query("""
            SELECT new com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupSummaryResponse(
                g.id, g.name, g.slug, g.avatar
            )
            FROM TransGroup g
            WHERE g.leader.id = :leaderId AND g.status = :status
    """)
    Optional<TransGroupSummaryResponse> findSummaryByLeaderIdAndStatus(
            @Param("leaderId") String leaderId,
            @Param("status") TransGroupStatus status);

    boolean existsByIdAndStatus(String id, TransGroupStatus status);

    boolean existsByIdAndLeaderIdAndStatus(String id, String leaderId, TransGroupStatus status);


    boolean existsByLeaderIdAndStatus(String leaderId, TransGroupStatus status);

    @Query("""
            SELECT COUNT(g) > 0 FROM TransGroup g
            JOIN g.members m
            WHERE g.id = :groupId and m.id = :memberId
            """)
    boolean isMemberOfGroup(String groupId, String memberId);

    @Query("""
            SELECT g.leader.id
            FROM TransGroup g
            WHERE g.id IN :groupIds
              AND g.status = :status
              AND g.leader.status = com.example.mymangaapp.mymangaapp.enums.UserStatus.ACTIVE
    """)
    List<String> findActiveLeaderIdsByGroupIds(
            @Param("groupIds") Collection<String> groupIds,
            @Param("status") TransGroupStatus status);

    @Query("""
            SELECT u.id
            FROM User u
            WHERE u.transGroup.id IN :groupIds
              AND u.transGroup.status = :status
              AND u.status = com.example.mymangaapp.mymangaapp.enums.UserStatus.ACTIVE
    """)
    List<String> findActiveMemberIdsByGroupIds(
            @Param("groupIds") Collection<String> groupIds,
            @Param("status") TransGroupStatus status);

    @Query("""
            SELECT tg.id
            FROM Manga m
            JOIN m.transGroups tg
            WHERE m.id = :mangaId AND tg.status = :status
    """)
    List<String> findGroupIdsByMangaIdAndStatus(
            @Param("mangaId") String mangaId,
            @Param("status") TransGroupStatus status);

}
