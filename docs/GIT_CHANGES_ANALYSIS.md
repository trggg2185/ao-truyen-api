# Phân tích các thay đổi mới trong Git (`mymangaapp`)

Tài liệu này tổng hợp và phân tích toàn bộ các thay đổi mới đang nằm ở **working tree (chưa commit)** so với commit `3160241` (`2026-10-29 23:32:27 +0700`) trên nhánh `main`.

## Tổng quan trạng thái Git

- **Commit gốc (`HEAD`)**: `3160241`
- **Phạm vi thay đổi chưa commit**:
  - **60 file được chỉnh sửa** (`+1125 / -1280` dòng).
  - **18 file mới (untracked)**: các tính năng đọc truyện, filter, migration Flyway, cấu hình production và unit test.
- **Mục tiêu tổng thể**:
  1. Bổ sung các tính năng MVP cho độc giả và nhóm dịch (tìm kiếm/lọc truyện, đọc và sửa chương kèm điều hướng trước/sau, bookmark, lịch sử đọc).
  2. Khắc phục các lỗi **concurrency / race condition / deadlock**, tăng cường **bảo mật** (JWT, Refresh Token Lua, Redis auth cache, Proxy IP, Rate Limit), **đồng bộ R2 với DB transaction**, chuẩn hoá validation/exception và bổ sung **Flyway migration** cho môi trường production.

---

## 1. Tính năng mới cho độc giả và nhóm dịch

### 1.1. Tìm kiếm, lọc đa tiêu chí và sắp xếp truyện (`GET /mangas`)

- **File liên quan**:
  - Mới: [MangaFilterRequest.java](../src/main/java/com/example/mymangaapp/mymangaapp/dto/manga/request/MangaFilterRequest.java)
  - Sửa: [MangaController.java](../src/main/java/com/example/mymangaapp/mymangaapp/controller/MangaController.java), [MangaService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/MangaService.java), [MangaRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/MangaRepository.java)
- **Thay đổi để làm gì**:
  - Nhận các tham số lọc tuỳ chọn qua `@Valid @ModelAttribute MangaFilterRequest`: `keyword` (tìm theo tên truyện hoặc tác giả), `status`, `categoryId`, `page`, `size`, `sortBy`.
  - Hỗ trợ sắp xếp theo `createdAt`, `latestChapterAt` (chấp nhận alias `updatedAt` từ client) và `totalViews`.
  - Đổi `MangaRepository.findPublicPage(...)` thành `searchPublicMangas(keyword, status, categoryId, pageable)`.
- **Tại sao lại thay đổi**:
  - `GET /mangas` trước đây chỉ liệt kê toàn bộ truyện theo trang, chưa hỗ trợ tìm kiếm và lọc.
  - Câu JPQL lọc `categoryId` dùng `EXISTS (SELECT 1 FROM m.categories c WHERE c.id = :categoryId)` thay vì `JOIN m.categories` để không làm nhân bản dòng `Manga` (tránh phải dùng `DISTINCT` gây tốn chi phí sort và giữ nguyên SQL `LIMIT/OFFSET` của DTO Projection).
  - `MangaService` escape các ký tự wildcard `!`, `%`, `_` (`LIKE LOWER(:keyword) ESCAPE '!'`) để người dùng nhập `%` hoặc `_` không gây quét toàn bảng hoặc trả kết quả sai.

### 1.2. Đọc chi tiết chương, điều hướng chương trước/sau và chỉnh sửa chương

- **File liên quan**:
  - Mới: [ChapterUpdateRequest.java](../src/main/java/com/example/mymangaapp/mymangaapp/dto/chapter/request/ChapterUpdateRequest.java)
  - Sửa: [ChapterController.java](../src/main/java/com/example/mymangaapp/mymangaapp/controller/ChapterController.java), [ChapterService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/ChapterService.java), [ChapterRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/ChapterRepository.java), [ChapterResponse.java](../src/main/java/com/example/mymangaapp/mymangaapp/dto/chapter/response/ChapterResponse.java), [ChapterMapper.java](../src/main/java/com/example/mymangaapp/mymangaapp/mapper/ChapterMapper.java), [ChapterSecurity.java](../src/main/java/com/example/mymangaapp/mymangaapp/security/component/ChapterSecurity.java), [SecutityConfig.java](../src/main/java/com/example/mymangaapp/mymangaapp/security/config/SecutityConfig.java)
- **Thay đổi để làm gì**:
  - Thêm endpoint công khai `GET /mangas/{mangaId}/chapters/{chapterId}` trả về `ChapterResponse` qua DTO Projection (`findResponse`) kèm danh sách ảnh và `prevChapterId` / `nextChapterId` (`findPreviousIds`, `findNextIds`), đồng thời gọi `chapterViewService.incrementView(...)`.
  - Thêm endpoint `PATCH /mangas/{mangaId}/chapters/{chapterId}` (yêu cầu quyền sửa chapter) cho phép cập nhật tuỳ chọn `chapterIndex`, `title`, và `pageUrls`.
  - Hàm `replacePages(...)` khi sửa danh sách ảnh sẽ giữ nguyên các URL ảnh cũ thuộc cùng chapter, chỉ gọi `storageService.promoteTmpFiles(...)` cho các URL mới từ `tmp/`, cập nhật lại `imageUrl` tại chỗ theo các hàng `pageNumber` hiện có, và chỉ xoá các ảnh bị loại khỏi danh sách sau khi DB transaction commit (`deleteReplacedAfterCommit`).
  - Cập nhật `manga.latestChapterAt` / `manga.latestChapterIndex` khi tạo, đổi `chapterIndex`, hoặc xoá chapter; khi xoá chapter cũng trừ `chapter.views` khỏi `manga.totalViews`.
  - Sửa tên hàm `canMofifyChapter` → `canModifyChapter` trong `ChapterSecurity`.
- **Tại sao lại thay đổi**:
  - Trước đây người dùng đọc truyện phải gọi rời rạc và không có ID chương liền trước/sau để chuyển chương, còn nhóm dịch chưa có API chỉnh sửa lại tiêu đề, số chương hoặc ảnh trang bị lỗi.
  - Bảng `page` có ràng buộc `UNIQUE (chapter_id, page_number)`. Nếu xoá rồi chèn lại hoặc đổi `pageNumber` trực tiếp khi người dùng đảo thứ tự ảnh, Hibernate có thể gặp lỗi đụng unique key tạm thời trước khi flush. Việc giữ nguyên thứ tự dòng `pageNumber = 1..N` và chỉ đổi `imageUrl` loại bỏ hoàn toàn xung đột này, đồng thời tránh upload/copy lại các trang không thay đổi.

### 1.3. Tủ truyện (Bookmarks) & Lịch sử đọc (Reading History)

- **File liên quan**:
  - Mới: [Bookmark.java](../src/main/java/com/example/mymangaapp/mymangaapp/entity/Bookmark.java), [ReadingHistory.java](../src/main/java/com/example/mymangaapp/mymangaapp/entity/ReadingHistory.java), [BookmarkRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/BookmarkRepository.java), [ReadingHistoryRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/ReadingHistoryRepository.java), [ReadingHistoryRequest.java](../src/main/java/com/example/mymangaapp/mymangaapp/dto/chapter/request/ReadingHistoryRequest.java), [ReadingHistoryResponse.java](../src/main/java/com/example/mymangaapp/mymangaapp/dto/chapter/response/ReadingHistoryResponse.java), [ReadingListService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/ReadingListService.java), [ReadingListController.java](../src/main/java/com/example/mymangaapp/mymangaapp/controller/ReadingListController.java)
  - Sửa: [UserService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/UserService.java)
- **Thay đổi để làm gì**:
  - Cung cấp các API cần đăng nhập:
    - `POST /mangas/{mangaId}/bookmarks` và `DELETE /mangas/{mangaId}/bookmarks` (thêm/xoá theo dõi truyện).
    - `GET /users/me/bookmarks` (danh sách truyện đang theo dõi, mặc định mới nhất trước).
    - `PUT /mangas/{mangaId}/reading-history` (lưu chương đọc gần nhất của user cho một bộ truyện).
    - `GET /users/me/reading-history` (danh sách truyện đã đọc, mới đọc gần đây nhất trước).
  - Dùng `INSERT ... ON DUPLICATE KEY UPDATE` trên khoá duy nhất `(user_id, manga_id)` cho cả bookmark lẫn reading history; gắn `@OnDelete(action = OnDeleteAction.CASCADE)` và dọn dữ liệu khi user tự xoá tài khoản trong `UserService.deleteMyAccount`.
- **Tại sao lại thay đổi**:
  - Hoàn thiện chức năng cốt lõi để giữ chân người dùng đã đăng nhập.
  - Thiết kế **1 dòng cho mỗi cặp `(user_id, manga_id)`** kết hợp upsert ở MySQL giúp thao tác bookmark mang tính idempotent, tránh race condition khi client gửi trùng request, và giữ bảng lịch sử đọc gọn nhẹ thay vì phình to theo mỗi lần bấm đọc chương.

---

## 2. Chống Race Condition, Deadlock và toàn vẹn dữ liệu

### 2.1. Đồng bộ lượt xem an toàn với Checkpoint và Lock Ordering

- **File liên quan**:
  - Mới: [ViewFlushCheckpoint.java](../src/main/java/com/example/mymangaapp/mymangaapp/entity/ViewFlushCheckpoint.java)
  - Sửa: [ChapterViewService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/ChapterViewService.java), [ViewFlushScheduler.java](../src/main/java/com/example/mymangaapp/mymangaapp/scheduler/ViewFlushScheduler.java)
- **Thay đổi để làm gì**:
  - Viết lại `ChapterViewService` sử dụng 3 Redis Lua script nguyên tử (`INCREMENT`, `CLAIM`, `ACKNOWLEDGE`), gắn một `_batch` UUID duy nhất cho lô đang nằm ở `mymangaapp:views:chapter:processing`.
  - `ViewFlushScheduler.flushViews()` chạy từng lô tối đa `500` chapter trong transaction `ISOLATION_READ_COMMITTED`, ghi nhận tiến độ `(batch_id, processed)` vào bảng MySQL `view_flush_checkpoint (id = 1)` trước khi xác nhận xoá hash trên Redis (`acknowledge`).
  - Trong `updateCounts(...)`, scheduler đọc các `manga_id` liên quan, lock `Manga` trước theo thứ tự tăng dần (`SELECT id FROM manga WHERE id IN (...) ORDER BY id FOR UPDATE`), sau đó đọc lại bảng `chapter` cho các manga đã lock rồi mới cộng dồn `chapter.views` và `manga.total_views`.
- **Tại sao lại thay đổi**:
  - **Chống cộng đúp hoặc mất view khi crash**: Ở bản cũ, nếu có >500 chapter cần flush mà lô 1 đã commit vào MySQL nhưng lô 2 gặp lỗi/crash, hash `processing` trên Redis vẫn còn nguyên → lần chạy sau sẽ cộng lại cả lô 1. Checkpoint lưu chung transaction với `UPDATE` giúp lần chạy lại tiếp tục đúng từ vị trí `processed`.
  - **Chống Deadlock**: Tất cả các luồng chỉnh sửa/xoá chapter hoặc manga (`ChapterService`, `MangaService`, `MangaTransGroupService`) đều được sửa để lock `Manga` trước (`findForUpdateById`). Việc `ViewFlushScheduler` cũng lock `Manga` trước theo thứ tự `ORDER BY id` đảm bảo mọi transaction giữ lock theo cùng một chiều, loại bỏ deadlock vòng tròn và bỏ qua an toàn các chapter vừa bị xoá ngay trước thời điểm lock.

### 2.2. Pessimistic Locking & `Isolation.READ_COMMITTED` cho các luồng ghi trọng yếu

- **File liên quan**:
  - Repositories: [UserRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/UserRepository.java), [TransGroupRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/TransGroupRepository.java), [MangaRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/MangaRepository.java), [GroupJoinRequestRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/GroupJoinRequestRepository.java), [GroupCreationRequestRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/GroupCreationRequestRepository.java)
  - Services: [GroupJoinRequestService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/GroupJoinRequestService.java), [GroupCreationRequestService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/GroupCreationRequestService.java), [TransGroupService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/TransGroupService.java), [TransGroupMemberService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/TransGroupMemberService.java), [MangaService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/MangaService.java), [MangaTransGroupService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/MangaTransGroupService.java), [UserService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/UserService.java)
- **Thay đổi để làm gì**:
  - Bổ sung `findByIdForUpdate` / `findForUpdateById` / `lockAllById` (dùng `@Lock(LockModeType.PESSIMISTIC_WRITE)` và `ORDER BY id`) để khoá bản ghi trước khi kiểm tra điều kiện và cập nhật.
  - Chuyển các transaction quan trọng sang `Isolation.READ_COMMITTED`.
  - Ở `GroupJoinRequestService` & `GroupCreationRequestService`: khoá `TransGroup` và `User` khi tạo/duyệt/từ chối đơn; khi user được duyệt vào một nhóm hoặc được duyệt lập nhóm mới thì xoá các đơn `PENDING` còn lại (`deletePendingByUserId`), đồng thời xử lý bản ghi `APPROVED` / `REJECTED` cũ của cùng `(transgroup_id, user_id)` nếu user từng nộp đơn trước đó. Bỏ `clearAutomatically = true` khỏi các hàm `@Modifying` ở `GroupJoinRequestRepository` và `UserRepository`.
  - Ở `TransGroupService.softDeleteGroupById`: lock toàn bộ `Manga` liên quan (`lockAllById`) trước khi kiểm tra truyện mồ côi (`orphanMangaIds`), khoá `leader`, dùng `deletePendingByGroupId`; ở `getGroupByIdOrSlug` và `MangaService.getMangasByGroupId`, chỉ trả về nhóm có trạng thái `APPROVED`.
  - Ở `MangaService` & `MangaTransGroupService`: lock `TransGroup` theo thứ tự ID khi tạo/cập nhật manga; lock `Manga` khi một nhóm rút khỏi truyện.
  - Ở `UserService`: khoá `User` khi tự xoá tài khoản, cập nhật, ban/unban; đổi username sau khi tự xoá thành `"deleted_" + currentUserId` (dùng full UUID thay vì 8 ký tự đầu); chặn `banUser` / `unbanUser` trên user đã `DELETED`.
- **Tại sao lại thay đổi**:
  - Ngăn race condition kinh điển ở InnoDB mức `REPEATABLE_READ` (nơi 2 transaction đọc snapshot cũ trước khi ghi): ví dụ 2 leader duyệt cùng 1 user vào 2 nhóm song song, 1 user vừa được duyệt join nhóm vừa được admin duyệt tạo nhóm mới, 2 nhóm dịch cuối cùng cùng rời 1 manga làm manga bị mồ côi, hoặc một nhóm bị soft-delete ngay giữa lúc tạo/sửa manga.
  - Giải quyết lỗi đụng ràng buộc `UNIQUE (transgroup_id, user_id, status)` khi từ chối hoặc duyệt lại user đã từng có đơn `REJECTED`/`APPROVED` ở cùng nhóm.
  - Tránh mất dữ liệu chưa flush hoặc detached entity trong Hibernate khi `@Modifying(clearAutomatically = true)` xoá sạch Persistence Context giữa transaction.

### 2.3. Đăng nhập Google đồng thời & khởi tạo dữ liệu an toàn

- **File liên quan**:
  - [SocialAccountService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/auth/SocialAccountService.java), [SequenceCounterRepository.java](../src/main/java/com/example/mymangaapp/mymangaapp/repository/SequenceCounterRepository.java), [SequenceCounterService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/SequenceCounterService.java), [InitApplicationConfig.java](../src/main/java/com/example/mymangaapp/mymangaapp/configuration/InitApplicationConfig.java)
- **Thay đổi để làm gì**:
  - `SocialAccountService.findOrCreateUserId` bọc `findOrCreate` trong `TransactionTemplate` có retry tối đa 3 lần khi gặp `DataIntegrityViolationException`; so sánh `adminEmail` bằng `equalsIgnoreCase`; khi trùng username cắt phần gốc tối đa 41 ký tự và nối `_` + 8 ký tự UUID.
  - `SequenceCounterRepository.ensureExists` dùng `INSERT ... ON DUPLICATE KEY UPDATE`; `SequenceCounterService.next` dùng `Math.incrementExact(value)`.
  - `InitApplicationConfig` chạy trong `TransactionTemplate`, gọi `ensureExists` cho `MANGA` và `TRANSGROUP`, dùng `createRoleIfMissing` cho từng role riêng lẻ thay vì chỉ chạy khi `roleRepository.count() == 0`.
- **Tại sao lại thay đổi**:
  - Nếu người dùng bấm login Google hai lần song song ở lần đầu tiên (hoặc hai user có prefix email giống nhau tạo tài khoản cùng lúc), transaction retry giúp tự hồi phục mà không báo lỗi 500/409 cho user mới.
  - `ensureExists` và `createRoleIfMissing` đảm bảo ứng dụng khởi động idempotent ngay cả khi DB đã có một phần dữ liệu hoặc nhiều instance khởi động cùng lúc.

---

## 3. Bảo mật, xác thực và tối ưu truy vấn Auth

### 3.1. Sửa lỗ hổng phân quyền `/users/me` và Cache xác thực trên Redis

- **File liên quan**:
  - [SecutityConfig.java](../src/main/java/com/example/mymangaapp/mymangaapp/security/config/SecutityConfig.java), [CustomUserDetailsService.java](../src/main/java/com/example/mymangaapp/mymangaapp/security/service/CustomUserDetailsService.java), [application.yaml](../src/main/resources/application.yaml)
- **Thay đổi để làm gì**:
  - Thêm `.requestMatchers(HttpMethod.GET, "/users/me", "/users/me/**").authenticated()` **trước** `GET_PUBLIC_ENDPOINTS` trong `SecutityConfig`.
  - Viết lại `CustomUserDetailsService` thành cache JSON `Account(username, roles)` trên Redis (`mymangaapp:auth:user:{userId}`, TTL 1 phút), bỏ `implements UserDetailsService` và tắt `UserDetailsServiceAutoConfiguration` trong `application.yaml`.
  - Khi cache miss, `CustomUserDetailsService` dùng `TransactionTemplate` + `userRepository.findByIdForUpdate(userId)` đọc DB và ghi vào Redis; ngược lại các thao tác làm đổi role hoặc status (`UserService`, `GroupJoinRequestService`, `TransGroupService`, `TransGroupMemberService`) đều lock cùng dòng `User` và gọi `authUsers.evict(userId)`.
- **Tại sao lại thay đổi**:
  - `GET_PUBLIC_ENDPOINTS` có rule `"/users/{username}"` nên trước đây khớp nhầm cả `/users/me`, khiến tầng filter cho phép request không đăng nhập đi qua.
  - Trước đây mọi request có Access Token đều chọc MySQL JOIN 3 bảng (`user`, `user_roles`, `role_permissions`). Cache trên Redis giảm tải đáng kể cho MySQL, đồng thời việc lock cùng dòng `User` khi đọc miss và khi evict đảm bảo nếu user vừa bị ban/đá khỏi nhóm thì cache cũ bị xoá ngay lập tức và luồng miss không ghi ngược dữ liệu cũ lên Redis.

### 3.2. Siết chặt xác thực JWT, Filter Chain và dọn log nhạy cảm

- **File liên quan**:
  - [JwtUtils.java](../src/main/java/com/example/mymangaapp/mymangaapp/security/utils/JwtUtils.java), [JwtAuthenticationFilter.java](../src/main/java/com/example/mymangaapp/mymangaapp/security/filter/JwtAuthenticationFilter.java), [AuthService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/auth/AuthService.java), [AuthController.java](../src/main/java/com/example/mymangaapp/mymangaapp/controller/AuthController.java)
- **Thay đổi để làm gì**:
  - `JwtUtils` tách thành `signedClaims(token)` (kiểm tra header đúng thuật toán `HS512`, verify chữ ký bằng `StandardCharsets.UTF_8`, kiểm tra `iss = "trg2k5.com"`, `sub` & `jti` khác rỗng, `exp` còn hạn) và `verifiedClaims(token)` (sau khi chữ ký hợp lệ mới kiểm tra blacklist trên Redis).
  - `JwtAuthenticationFilter` thêm `return;` ngay sau `resolver.resolveException(...)`.
  - `AuthService.introspect` kiểm tra thêm `userRepository.existsByIdAndStatus(claims.getSubject(), UserStatus.ACTIVE)`; `AuthService.logout` dùng `signedClaims` và `Math.ceilDiv(remaining, 1000)` cho TTL blacklist; `AuthService.login` và `refresh` lock `User` bằng `findByIdForUpdate`.
  - `AuthController` xoá toàn bộ 3 dòng `log.info` in Access Token / Refresh Token và sửa typo tên biến `refeshToken` → `refreshToken`.
- **Tại sao lại thay đổi**:
  - Tránh bị tấn công làm nghẽn Redis bằng JWT giả mạo (vì code cũ check Redis trước khi verify chữ ký HMAC), tránh algorithm confusion, tránh token của user vừa bị ban vẫn `introspect` trả `true`, và loại bỏ ngay lỗ hổng lộ token thô trong file log.

### 3.3. Atomic Refresh Token Rotation trong Lua Script

- **File liên quan**:
  - [refresh_token.lua](../src/main/resources/refresh_token.lua), [RefreshTokenService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/RefreshTokenService.java)
- **Thay đổi để làm gì**:
  - Chuyển toàn bộ các thao tác `create`, `rotate`, `revoke`, `revoke-user` vào trong `refresh_token.lua`, dùng `redis.replicate_commands()` khi gọi `TIME`, chuyển timestamp sang mili-giây (`usedAtMs`, `PEXPIRE`, `PX`, có fallback `usedAt * 1000`).
- **Tại sao lại thay đổi**:
  - Trước đây việc tạo key `token:`, `family:`, `user:` và thu hồi family khi bị tái sử dụng được thực hiện qua nhiều lệnh Redis rời nhau ở Java, dễ phát sinh trạng thái không đồng nhất hoặc race condition khi nhiều request refresh/logout/ban xảy ra cùng lúc. Thực thi trọn vẹn trong Lua đảm bảo tính nguyên tử 100% và grace period chính xác tới mili-giây.

### 3.4. Chống giả mạo Client IP & bypass Rate Limit

- **File liên quan**:
  - [HttpUtils.java](../src/main/java/com/example/mymangaapp/mymangaapp/utils/HttpUtils.java), [RateLimitAspect.java](../src/main/java/com/example/mymangaapp/mymangaapp/aop/RateLimitAspect.java), [application.yaml](../src/main/resources/application.yaml), [.env.example](../.env.example)
- **Thay đổi để làm gì**:
  - `HttpUtils.getClientIp` bỏ việc tự đọc các header `X-Forwarded-For`, `X-Real-IP`, `Proxy-Client-IP`, `WL-Proxy-Client-IP` và chỉ gọi `request.getRemoteAddr()`.
  - Bổ sung cấu hình Tomcat proxy ở `application.yaml`: `server.forward-headers-strategy: ${FORWARD_HEADERS_STRATEGY:none}` và `server.tomcat.remoteip.internal-proxies: '${TRUSTED_PROXY_IP_REGEX:(?!)}'`.
  - `RateLimitAspect` thay `request.getRequestURI()` bằng `request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)`.
- **Tại sao lại thay đổi**:
  - Header `X-Forwarded-For` do ứng dụng tự đọc có thể bị client giả mạo để qua mặt `@RateLimit` theo IP hoặc spam view. Giao cho Tomcat `RemoteIpValve` với regex proxy tin cậy giúp `request.getRemoteAddr()` an toàn khi đứng sau Nginx/Cloudflare.
  - Dùng `BEST_MATCHING_PATTERN_ATTRIBUTE` (ví dụ `/mangas/{id}/chapters/{chapterId}`) gom tất cả request cùng endpoint vào một bucket thay vì tạo key Redis riêng cho từng ID truyện/chương.

---

## 4. Đồng bộ Cloud Storage (Cloudflare R2) với DB Transaction

- **File liên quan**:
  - [StorageService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/storage/StorageService.java), [StorageCleanup.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/storage/StorageCleanup.java), [ObjectStorage.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/storage/ObjectStorage.java), [CloudStorageConfig.java](../src/main/java/com/example/mymangaapp/mymangaapp/security/config/CloudStorageConfig.java), [MangaMapper.java](../src/main/java/com/example/mymangaapp/mymangaapp/mapper/MangaMapper.java), [MangaService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/MangaService.java), [TransGroupService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/TransGroupService.java), [UserService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/UserService.java)
- **Thay đổi để làm gì**:
  - Thêm `putPermanent(...)` để đăng ký xoá file vừa upload nếu transaction bị rollback (`registerDeleteOnRollback`, sửa điều kiện thành `status != STATUS_ROLLED_BACK`).
  - Thêm `deleteReplacedAfterCommit(...)` và `StorageCleanup.deleteKeysAfterCommit(...)` để chỉ xoá các object key cũ bất đồng bộ sau khi DB commit, thay cho việc các service tự gọi `objectStorage.deleteFilesWithPrefix(...)` ngay giữa transaction.
  - Ở `MangaMapper.updateMangaFromRequest`, thêm `@Mapping(target = "coverImageUrl", ignore = true)` để MapStruct không ghi đè URL `tmp/` lên entity trước khi `MangaService` promote ảnh và lấy URL cũ đem dọn.
  - Bắt `S3Exception` có HTTP `404` trong `promoteTmpFiles` để trả `ResponseCode.FILE_INVALID` (400).
  - Thêm `@DependsOn("s3Client")` và `destroyMethod = "close"` cho bean `storageExecutor` trong `CloudStorageConfig`.
- **Tại sao lại thay đổi**:
  - Xoá file R2 ngay trong transaction DB khiến dữ liệu bị mất vĩnh viễn nếu DB rollback sau đó; ngược lại upload ảnh mới mà DB rollback sẽ để rác trên R2.
  - Khi tắt app, `@DependsOn("s3Client")` đảm bảo `storageExecutor` hoàn tất các tác vụ xoá bất đồng bộ trước khi `s3Client` bị đóng.

---

## 5. Chuẩn hoá Validation, Exception, Phân trang và Slug

- **File liên quan**:
  - [GlobalExceptionHandler.java](../src/main/java/com/example/mymangaapp/mymangaapp/exception/GlobalExceptionHandler.java), [ResponseCode.java](../src/main/java/com/example/mymangaapp/mymangaapp/exception/ResponseCode.java)
  - [MangaCreationRequest.java](../src/main/java/com/example/mymangaapp/mymangaapp/dto/manga/request/MangaCreationRequest.java), [MangaUpdateRequest.java](../src/main/java/com/example/mymangaapp/mymangaapp/dto/manga/request/MangaUpdateRequest.java), [ChapterRequest.java](../src/main/java/com/example/mymangaapp/mymangaapp/dto/chapter/request/ChapterRequest.java)
  - [RoleService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/RoleService.java), [PaginationUtils.java](../src/main/java/com/example/mymangaapp/mymangaapp/utils/PaginationUtils.java), [PageService.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/PageService.java), [SlugUtils.java](../src/main/java/com/example/mymangaapp/mymangaapp/utils/SlugUtils.java), [UsernameGenerator.java](../src/main/java/com/example/mymangaapp/mymangaapp/utils/UsernameGenerator.java), [TransGroupMapper.java](../src/main/java/com/example/mymangaapp/mymangaapp/mapper/TransGroupMapper.java)
- **Thay đổi để làm gì & Tại sao**:
  - **Exception Handling**: Gộp gọn `GlobalExceptionHandler`, thêm handler cho `NoResourceFoundException` (`ENDPOINT_NOT_FOUND` 404), `HttpRequestMethodNotSupportedException` (`METHOD_NOT_ALLOWED` 405), `MissingServletRequestPartException` (`FILE_REQUIRED` 400), `MethodArgumentTypeMismatchException` / `MissingRequestValueException` / `HandlerMethodValidationException` (`FIELD_VALUE_INVALID` 400), `InvalidFormatException` (`FIELD_VALUE_INVALID` 400); đổi HTTP status của `URL_INVALID` và `HTTP_MESSAGE_NOT_READABLE` sang `400 BAD_REQUEST`; xử lý an toàn trường hợp binding failure hoặc validation message không khớp `ResponseCode` (tránh NPE / 500).
  - **Validation DTO & Role**: Validate từng phần tử trong collection (`Set<@NotNull @Positive Long>`, `List<@NotBlank String>`, `@Pattern` chặn tên chỉ toàn khoảng trắng khi update manga). `RoleService` kiểm tra `permissions.size() != new HashSet<>(request.getPermissions()).size()` để không bỏ lọt permission không tồn tại, và cấm xoá 3 role hệ thống (`ADMIN`, `USER`, `TRANSLATOR`).
  - **Pagination**: `PaginationUtils.createPageable(page, size, sortBy, defaultSort, allowedSorts...)` cho phép mỗi endpoint truyền danh sách cột sort hợp lệ riêng (sửa lỗi trước đây fix cứng `updatedAt`, `chapterIndex` gây lỗi khi sort `User`, `Manga`, `TransGroup`), clamp `page` theo `(Integer.MAX_VALUE - 1) / safeSize` tránh tràn số khi tính `offset`, và luôn thêm `"id"` làm tie-breaker để thứ tự phân trang ổn định. `PageService` whitelist `sortBy` và kiểm tra chapter tồn tại nếu danh sách trang rỗng.
  - **Slug & Username**: `SlugUtils.generateSlug(input, number, maxLength)` cắt phần slug gốc vừa giới hạn cột DB (`300` cho manga, `100` cho nhóm dịch) và fallback `"untitled"` khi tên chỉ toàn ký tự đặc biệt; `TransGroupService.groupSlug` kiểm tra `isSlugTaken` để tránh đụng slug nhóm cũ chưa có hậu tố sequence; `UsernameGenerator` giới hạn tối đa 50 ký tự.

---

## 6. Hạ tầng Production (Flyway, Profile `prod`, Docs) & Unit Tests

- **Flyway & Cấu hình triển khai**:
  - Thêm `flyway-core` và `flyway-mysql` vào [pom.xml](../pom.xml).
  - Thêm [application-prod.yaml](../src/main/resources/application-prod.yaml) bật Flyway (`enabled: true`, `baseline-on-migrate: false`), đặt Hibernate `ddl-auto: validate`, `show-sql: false`, `app.auth.cookie.secure: true`; tắt `spring.flyway.enabled` và `spring.data.redis.repositories.enabled` ở [application.yaml](../src/main/resources/application.yaml) cho môi trường dev.
  - Thêm [V1__init_schema.sql](../src/main/resources/db/migration/V1__init_schema.sql) (schema nền) và [V2__reading_lists_and_view_checkpoint.sql](../src/main/resources/db/migration/V2__reading_lists_and_view_checkpoint.sql) (tạo bảng `bookmark`, `reading_history`, `view_flush_checkpoint`, thêm các index phục vụ sort/filter, backfill `latest_chapter_at` / `latest_chapter_index` / `total_views` cho `manga`, và đồng bộ `sequence_counter`).
  - Cập nhật [.env.example](../.env.example), [README.md](../README.md) (thêm hướng dẫn migration production & reverse proxy) và [FRONTEND_API_SPEC.md](../FRONTEND_API_SPEC.md) (cập nhật đặc tả API mới).
- **Unit Tests mới**:
  - [JwtUtilsTest.java](../src/test/java/com/example/mymangaapp/mymangaapp/security/utils/JwtUtilsTest.java): xác minh chữ ký JWT được kiểm tra trước khi gọi Redis revocation store.
  - [ChapterServiceTest.java](../src/test/java/com/example/mymangaapp/mymangaapp/service/ChapterServiceTest.java): kiểm tra giữ ảnh cũ khi reorder + dọn ảnh bỏ đi sau commit, và từ chối `chapterIndex` trùng trước khi promote ảnh.
  - [PaginationUtilsTest.java](../src/test/java/com/example/mymangaapp/mymangaapp/utils/PaginationUtilsTest.java): kiểm tra whitelist sort, clamp size/page và tie-breaker `id`.
  - [SlugUtilsTest.java](../src/test/java/com/example/mymangaapp/mymangaapp/utils/SlugUtilsTest.java): kiểm tra giới hạn độ dài slug và fallback `untitled`.

---

## 7. Điểm cần lưu ý khi rà soát trước khi commit / deploy

- Trong [ImageProcessor.java](../src/main/java/com/example/mymangaapp/mymangaapp/service/storage/ImageProcessor.java), đoạn kiểm tra `MAX_PIXELS = 40_000_000L` ở `readImage(...)` hiện đang bị comment lại (và việc thêm `@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)` làm `OUTPUT_EXTENSION` và `OUTPUT_CONTENT_TYPE` mất từ khoá `final`). Việc bỏ giới hạn tổng số pixel có thể làm mất lớp bảo vệ chống `OutOfMemoryError` nếu người dùng upload ảnh có kích thước pixel quá lớn.
- Các thay đổi trên mới được phân tích tĩnh trên mã nguồn, chưa chạy biên dịch hay bộ test (`.\mvnw.cmd test`) trong phiên kiểm tra này.
