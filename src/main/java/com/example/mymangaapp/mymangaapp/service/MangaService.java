package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.constant.SequenceCounterConstants;
import com.example.mymangaapp.mymangaapp.dto.category.response.CategoryResponse;
import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.dto.manga.request.MangaCreationRequest;
import com.example.mymangaapp.mymangaapp.dto.manga.request.MangaFilterRequest;
import com.example.mymangaapp.mymangaapp.dto.manga.request.MangaUpdateRequest;
import com.example.mymangaapp.mymangaapp.dto.manga.response.MangaManagementResponse;
import com.example.mymangaapp.mymangaapp.dto.manga.response.MangaResponse;
import com.example.mymangaapp.mymangaapp.dto.manga.response.MangaSummaryResponse;
import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupManagementResponse;
import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupSummaryResponse;
import com.example.mymangaapp.mymangaapp.entity.Category;
import com.example.mymangaapp.mymangaapp.entity.Manga;
import com.example.mymangaapp.mymangaapp.entity.TransGroup;
import com.example.mymangaapp.mymangaapp.enums.MangaStatus;
import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.event.NotificationEvent;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.mapper.MangaMapper;
import com.example.mymangaapp.mymangaapp.repository.CategoryRepository;
import com.example.mymangaapp.mymangaapp.repository.ChapterRepository;
import com.example.mymangaapp.mymangaapp.repository.MangaRepository;
import com.example.mymangaapp.mymangaapp.repository.TransGroupRepository;
import com.example.mymangaapp.mymangaapp.repository.projection.MangaCategoryProjection;
import com.example.mymangaapp.mymangaapp.repository.projection.MangaTransGroupProjection;
import com.example.mymangaapp.mymangaapp.security.utils.SecurityUtils;
import com.example.mymangaapp.mymangaapp.service.storage.StorageCleanup;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.lang.NonNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.stream.Collectors;

@Service @Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional(readOnly = true)
public class MangaService {

    MangaRepository mangaRepository;
    ChapterRepository chapterRepository;
    TransGroupRepository transGroupRepository;
    CategoryRepository categoryRepository;

    MangaMapper mangaMapper;

    StorageService storageService;
    SequenceCounterService sequenceCounterService;
    StorageCleanup storageCleanup;
    ApplicationEventPublisher eventPublisher;
    TransactionTemplate transactions;

    // ----------------------------chức năng dành cho leader nhóm ---------------------------------//

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MangaResponse createManga(@NonNull MangaCreationRequest request) {
        String currentUserId = SecurityUtils.getCurrentUserId();

        TransGroupSummaryResponse myGroup = transGroupRepository
                .findSummaryByLeaderIdAndStatus(currentUserId, TransGroupStatus.APPROVED)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));

        String mangaId = UUID.randomUUID().toString();
        String coverPrefix = StorageKeysUtils.mangaCoverPrefix(mangaId);
        String promotedCoverUrl = null;
        if (request.getCoverImageUrl() != null && !request.getCoverImageUrl().isEmpty()) {
            // Copy ảnh bìa NGOÀI transaction DB để không giữ khoá SequenceCounter('MANGA')
            promotedCoverUrl = storageService.promoteTmpFile(
                    request.getCoverImageUrl(), StorageKeysUtils.mangaCover(mangaId));
        }

        final String finalCoverUrl = promotedCoverUrl;
        try {
            return transactions.execute(status -> {
                Set<String> groupIds = new HashSet<>();
                groupIds.add(myGroup.getId());
                if (request.getTransGroups() != null) {
                    groupIds.addAll(request.getTransGroups());
                }

                List<TransGroup> transGroups = transGroupRepository.lockAllById(groupIds);
                if (transGroups.size() != groupIds.size()
                        || transGroups.stream().anyMatch(group -> group.getStatus() != TransGroupStatus.APPROVED)) {
                    throw new AppException(ResponseCode.TRANSGROUP_NOT_FOUND);
                }
                if (transGroups.stream().noneMatch(group -> group.getId().equals(myGroup.getId())
                        && group.getLeader().getId().equals(currentUserId))) {
                    throw new AppException(ResponseCode.UNAUTHORIZED);
                }

                List<Category> categories = categoryRepository.findAllById(request.getCategoryIds());
                if (categories.isEmpty() || categories.size() != request.getCategoryIds().size()) {
                    throw new AppException(ResponseCode.CATEGORY_NOT_FOUND);
                }

                Manga manga = mangaMapper.toManga(request);
                manga.setId(mangaId);
                manga.setCategories(new HashSet<>(categories));
                manga.setTransGroups(new HashSet<>(transGroups));

                long sequenceNumber = sequenceCounterService.next(SequenceCounterConstants.MANGA);
                String slug = SlugUtils.generateSlug(manga.getName(), sequenceNumber, 300);

                manga.setSequenceNumber(sequenceNumber);
                manga.setSlug(slug);
                if (finalCoverUrl != null) {
                    manga.setCoverImageUrl(finalCoverUrl);
                }

                Manga saved = mangaRepository.save(manga);

                Set<String> collabGroupIds = new HashSet<>(groupIds);
                collabGroupIds.remove(myGroup.getId());
                if (!collabGroupIds.isEmpty()) {
                    eventPublisher.publishEvent(NotificationEvent.builder()
                            .type(NotificationType.MANGA_COLLAB_ADDED)
                            .actorId(currentUserId)
                            .title("Được thêm vào dịch chung truyện")
                            .message("Nhóm của bạn đã được mời dịch chung bộ truyện \"" + saved.getName() + "\".")
                            .targetUrl("/mangas/" + saved.getSlug())
                            .teamGroupIds(collabGroupIds)
                            .build());
                }

                return mangaMapper.toMangaResponse(saved);
            });
        } catch (RuntimeException ex) {
            if (finalCoverUrl != null) {
                storageService.deleteUrlsAsync(List.of(finalCoverUrl), coverPrefix);
            }
            throw ex;
        }
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @PreAuthorize("@mangaSec.isLeaderOfManga(#mangaId)")
    public MangaResponse updateMangaById(@NonNull String mangaId, @NonNull MangaUpdateRequest request) {
        String currentUserId = SecurityUtils.getCurrentUserId();
        String coverPrefix = StorageKeysUtils.mangaCoverPrefix(mangaId);
        String promotedCoverUrl = null;
        if (request.getCoverImageUrl() != null && !request.getCoverImageUrl().isEmpty()) {
            promotedCoverUrl = storageService.promoteTmpFile(
                    request.getCoverImageUrl(), StorageKeysUtils.mangaCover(mangaId));
        }

        final String finalCoverUrl = promotedCoverUrl;
        try {
            return transactions.execute(status -> {
                Set<String> requestedGroups = request.getAddTransGroups();
                List<TransGroup> lockedGroups = requestedGroups == null || requestedGroups.isEmpty()
                        ? List.of() : transGroupRepository.lockAllById(requestedGroups);
                Manga manga = mangaRepository
                        .findForUpdateById(mangaId)
                        .orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND));

                // Kiểm tra lại quyền sau khi đã khoá dòng manga để tránh TOCTOU
                if (!mangaRepository.isLeaderOfManga(currentUserId, mangaId, TransGroupStatus.APPROVED)) {
                    throw new AppException(ResponseCode.UNAUTHORIZED);
                }

                if (request.getName() != null && !request.getName().equals(manga.getName())) {
                    String slug = SlugUtils.generateSlug(request.getName(), manga.getSequenceNumber(), 300);
                    manga.setSlug(slug);
                }
                String oldCoverUrl = manga.getCoverImageUrl();
                mangaMapper.updateMangaFromRequest(manga, request);

                if (request.getCategoryIds() != null && !request.getCategoryIds().isEmpty()) {
                    List<Category> categories = categoryRepository.findAllById(request.getCategoryIds());
                    if (categories.isEmpty() || categories.size() != request.getCategoryIds().size()) {
                        throw new AppException(ResponseCode.CATEGORY_NOT_FOUND);
                    }

                    Set<Category> currentCategories = manga.getCategories();
                    Set<Category> newCategories = new HashSet<>(categories);
                    currentCategories.removeIf(category -> !newCategories.contains(category));
                    currentCategories.addAll(newCategories);
                }

                if (finalCoverUrl != null) {
                    storageService.deleteReplacedAfterCommit(oldCoverUrl, coverPrefix);
                    manga.setCoverImageUrl(finalCoverUrl);
                }

                addGroups(manga, requestedGroups, lockedGroups);

                return mangaMapper.toMangaResponse(mangaRepository.save(manga));
            });
        } catch (RuntimeException ex) {
            if (finalCoverUrl != null) {
                storageService.deleteUrlsAsync(List.of(finalCoverUrl), coverPrefix);
            }
            throw ex;
        }
    }

    /*
     * Lấy chi tiết truyện cho Leader chỉnh sửa (GET /mangas/{mangaId}/management):
     * Kết hợp DTO-based Projection (findManagementById) và Interface-based Projection
     * (findCategoryProjectionsByMangaIds + findTransGroupProjectionsByMangaIds) thay vì dùng @EntityGraph.
     */
    public MangaManagementResponse getMangaForManagementById(@NonNull String mangaId) {
        String currentUserId = SecurityUtils.getCurrentUserId();

        if (!mangaRepository.isLeaderOfManga(currentUserId, mangaId, TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        MangaManagementResponse response = mangaRepository
                .findManagementById(mangaId)
                .orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND));

        TransGroupSummaryResponse myGroup = transGroupRepository
                .findSummaryByLeaderIdAndStatus(currentUserId, TransGroupStatus.APPROVED)
                .orElseThrow(() -> new AppException(ResponseCode.TRANSGROUP_NOT_FOUND));

        Set<CategoryResponse> categories = mangaRepository
                .findCategoryProjectionsByMangaIds(List.of(mangaId))
                .stream()
                .map(p -> new CategoryResponse(p.getCategoryId(), p.getName(), p.getDescription()))
                .collect(Collectors.toSet());
        response.setCategories(categories);

        List<MangaTransGroupProjection> activeGroups = mangaRepository
                .findTransGroupProjectionsByMangaIds(List.of(mangaId))
                .stream()
                .filter(g -> g.getStatus() == TransGroupStatus.APPROVED)
                .toList();

        List<TransGroupManagementResponse> groupResponses = activeGroups.stream()
                .map(g -> TransGroupManagementResponse.builder()
                        .id(g.getGroupId())
                        .name(g.getName())
                        .slug(g.getSlug())
                        .avatar(g.getAvatar())
                        .canRemove(g.getGroupId().equals(myGroup.getId()) && activeGroups.size() > 1)
                        .build())
                .toList();

        response.setTransGroups(groupResponses);
        return response;
    }

    // ----------------------------chức năng dành cho admin hoặc leader nhóm-----------------------------------

    @Transactional
    public void deleteMangaById(@NonNull String mangaId) {
        Manga manga = mangaRepository
                .findForUpdateById(mangaId)
                .orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND));

        String currentUserId = SecurityUtils.getCurrentUserId();

        if (!SecurityUtils.isAdmin() && !mangaRepository.isLeaderOfManga(currentUserId, manga.getId(), TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        mangaRepository.deletePagesById(manga.getId());
        mangaRepository.deleteChaptersById(manga.getId());
        mangaRepository.deleteCategoryLinks(manga.getId());
        mangaRepository.deleteGroupLinks(manga.getId());
        mangaRepository.deleteRowById(manga.getId());

        storageCleanup.deletePrefixAfterCommit(StorageKeysUtils.mangaPrefix(manga.getId()));
    }

    // -------------------------chức năng chỉ dành cho admin --------------------------------//

    // Dùng DTO-based Projection truy vấn thẳng ra Page<MangaSummaryResponse>
    public PaginatedResponse<MangaSummaryResponse> getMangas(
            MangaStatus status, int page,
            int size, String sortBy
    ) {
        Pageable pageable = PaginationUtils.createPageable(page, size, sortBy, "createdAt", "updatedAt", "name", "totalViews");
        Page<MangaSummaryResponse> dtoPage = mangaRepository.findSummaries(status, pageable);
        return PaginatedResponse.of(dtoPage);
    }

    // -----------------------------chức năng public (cho khách) --------------------------------//

    /*
     * Lấy danh sách truyện trang chủ có phân trang (GET /mangas):
     * 1. Gọi searchPublicMangas(...) dùng DTO-based Projection lấy đúng 24 dòng MangaResponse dưới DB.
     * 2. Gọi populateRelations(...) dùng Interface-based Projection nạp toàn bộ categories và transGroups
     *    của 24 bộ truyện đó chỉ bằng 2 câu query `WHERE m.id IN (...)`.
     */
    public PaginatedResponse<MangaResponse> getMangas(MangaFilterRequest filter) {
        String sortBy = "updatedAt".equals(filter.getSortBy()) ? "latestChapterAt" : filter.getSortBy();
        Pageable pageable = PaginationUtils.createPageable(filter.getPage(), filter.getSize(), sortBy,
                "createdAt", "latestChapterAt", "totalViews");
        String keyword = filter.getKeyword();
        if (keyword != null && !keyword.isBlank()) {
            keyword = "%" + keyword.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        } else {
            keyword = null;
        }
        Page<MangaResponse> dtoPage = mangaRepository.searchPublicMangas(
                keyword, filter.getStatus(), filter.getCategoryId(), pageable);
        populateRelations(dtoPage.getContent());

        return PaginatedResponse.of(dtoPage);
    }

    // trang home sẽ gọi endpoint này
    // Lấy ds 20 truyện tranh mới cập nhật các chap mới
    public List<MangaResponse> getTop20RecentlyUpdatedMangas() {

        List<MangaResponse> responses = mangaRepository
                .findRecentlyUpdatedMangas(PageRequest.of(0, 20));

        // Nạp các thể loại truyện và các nhóm dịch
        populateRelations(responses);

        return responses;
    }

    public List<MangaResponse> getTop10NewlyMangas() {
        List<MangaResponse> responses = mangaRepository
                .findNewlyMangas(PageRequest.of(0, 10));

        // Nạp các thể loại truyện và các nhóm dịch
        populateRelations(responses);

        return responses;
    }

    // Lấy danh sách các bộ truyện mà nhóm đang tham gia dịch bằng DTO-based Projection
    public PaginatedResponse<MangaSummaryResponse> getMangasByGroupId(
            @NonNull String groupId, int page,
            int size, @NonNull String sortBy,
            boolean includeEmpty
    ) {
        if (!transGroupRepository.existsByIdAndStatus(groupId, TransGroupStatus.APPROVED)) {
            throw new AppException(ResponseCode.TRANSGROUP_NOT_FOUND);
        }

        boolean allowEmpty = includeEmpty && canViewGroupDrafts(groupId);
        Pageable pageable = PaginationUtils.createPageable(page, size, sortBy, "createdAt", "updatedAt", "name", "totalViews");

        Page<MangaSummaryResponse> dtoPage = mangaRepository
                .findSummariesByGroupId(groupId, allowEmpty, pageable);

        return PaginatedResponse.of(dtoPage);
    }

    /*
     * Xem chi tiết 1 bộ truyện theo ID hoặc Slug (GET /mangas/{idOrSlug}):
     * Truyện chưa có chương nào chỉ hiển thị cho ADMIN hoặc thành viên/leader nhóm đang dịch truyện đó.
     */
    public MangaResponse getMangaByIdOrSlug(@NonNull String idOrSlug) {
        MangaResponse response = UUIDUtils.isUuid(idOrSlug)
                ? mangaRepository
                        .findProjectedById(idOrSlug)
                        .orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND))
                : mangaRepository
                        .findProjectedBySlug(idOrSlug)
                        .orElseThrow(() -> new AppException(ResponseCode.MANGA_NOT_FOUND));

        if (!chapterRepository.existsByMangaId(response.getId()) && !canViewMangaDraft(response.getId())) {
            throw new AppException(ResponseCode.MANGA_NOT_FOUND);
        }

        populateRelations(List.of(response));
        return response;
    }

    private boolean canViewGroupDrafts(String groupId) {
        if (SecurityUtils.isAdmin()) {
            return true;
        }
        return SecurityUtils.findCurrentUserId()
                .map(userId -> transGroupRepository.existsByIdAndLeaderIdAndStatus(groupId, userId, TransGroupStatus.APPROVED)
                        || transGroupRepository.isMemberOfGroup(groupId, userId))
                .orElse(false);
    }

    private boolean canViewMangaDraft(String mangaId) {
        if (SecurityUtils.isAdmin()) {
            return true;
        }
        return SecurityUtils.findCurrentUserId()
                .map(userId -> mangaRepository.isMemberOrLeaderOfAnyGroupOfManga(userId, mangaId, TransGroupStatus.APPROVED))
                .orElse(false);
    }

    // --------------------------method private --------------------------------------

    /*
     * Hàm phụ trợ nạp batch categories và transGroups cho danh sách MangaResponse
     * thông qua 2 Interface-based Projection (MangaCategoryProjection & MangaTransGroupProjection).
     *
     * Cách hoạt động:
     * - Thu thập toàn bộ mangaIds từ danh sách DTO.
     * - Bắn 1 câu SQL lấy tất cả cặp (mangaId, Category) -> gom nhóm vào Map<String, Set<CategoryResponse>>.
     * - Bắn 1 câu SQL lấy tất cả cặp (mangaId, TransGroup) -> gom nhóm vào Map<String, List<TransGroupSummaryResponse>>.
     * - Gán ngược vào từng phần tử MangaResponse trong bộ nhớ với độ phức tạp O(1) tra cứu Map.
     */
    private void populateRelations(List<MangaResponse> mangas) {
        if (mangas.isEmpty()) {
            return;
        }

        List<String> mangaIds = mangas.stream()
                .map(MangaResponse::getId)
                .toList();

        Map<String, Set<CategoryResponse>> categoriesByMangaId = mangaRepository
                .findCategoryProjectionsByMangaIds(mangaIds)
                .stream()
                .collect(Collectors.groupingBy(
                        MangaCategoryProjection::getMangaId,
                        Collectors.mapping(
                                p -> new CategoryResponse(p.getCategoryId(), p.getName(), p.getDescription()),
                                Collectors.toSet()
                        )
                ));

        Map<String, List<TransGroupSummaryResponse>> groupsByMangaId = mangaRepository
                .findTransGroupProjectionsByMangaIds(mangaIds)
                .stream()
                .collect(Collectors.groupingBy(
                        MangaTransGroupProjection::getMangaId,
                        Collectors.mapping(
                                p -> new TransGroupSummaryResponse(p.getGroupId(), p.getName(), p.getSlug(), p.getAvatar()),
                                Collectors.toList()
                        )
                ));

        for (MangaResponse manga : mangas) {
            manga.setCategories(categoriesByMangaId.getOrDefault(manga.getId(), Collections.emptySet()));
            manga.setTransGroups(groupsByMangaId.getOrDefault(manga.getId(), Collections.emptyList()));
        }
    }

    private void addGroups(Manga manga, Set<String> addIds, List<TransGroup> lockedGroups) {
        if (addIds == null || addIds.isEmpty())
            return;

        Set<String> existingIds = manga.getTransGroups()
                .stream()
                .map(TransGroup::getId)
                .collect(Collectors.toSet());

        Set<String> newIds = new HashSet<>(addIds);
        newIds.removeAll(existingIds);

        if (newIds.isEmpty())
            return;

        List<TransGroup> newTransGroups = lockedGroups.stream()
                .filter(group -> newIds.contains(group.getId()) && group.getStatus() == TransGroupStatus.APPROVED)
                .toList();

        if (newTransGroups.size() != newIds.size())
            throw new AppException(ResponseCode.TRANSGROUP_NOT_FOUND);

        manga.getTransGroups().addAll(newTransGroups);

        eventPublisher.publishEvent(NotificationEvent.builder()
                .type(NotificationType.MANGA_COLLAB_ADDED)
                .actorId(SecurityUtils.getCurrentUserId())
                .title("Được thêm vào dịch chung truyện")
                .message("Nhóm của bạn đã được thêm vào dịch chung bộ truyện \"" + manga.getName() + "\".")
                .targetUrl("/mangas/" + manga.getSlug())
                .teamGroupIds(newIds)
                .build());
    }

}
