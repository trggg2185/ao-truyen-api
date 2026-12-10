# Ảo Truyện API (`ao-truyen-api`)

Backend REST API & Realtime WebSocket server cho nền tảng đọc truyện tranh (Manga) và quản lý nhóm dịch **Ảo Truyện**.

- **Frontend Repository:** [ao-truyen-web-app](https://github.com/trggg2185/ao-truyen-web-app)
- **API Specification:** [`FRONTEND_API_SPEC.md`](FRONTEND_API_SPEC.md)
- **Live Demo:** *(Cập nhật link sau khi deploy)*

---

## Kiến trúc hệ thống

```mermaid
flowchart LR
    Client["React SPA (Vite + TypeScript)"]
    API["Spring Boot 3.5 API & STOMP WS"]
    MySQL[("MySQL 8 (Flyway V1-V5)")]
    Redis[("Redis (Cache / Lua / PubSub)")]
    R2[("Cloudflare R2 (WebP Images)")]
    Google["Google OAuth2"]

    Client -- "REST + HttpOnly Refresh Cookie" --> API
    Client -- "STOMP WebSocket (/ws)" --> API
    Client -- "Load WebP Pages (CDN)" --> R2
    API -- "JPA Projections + JdbcTemplate Batch" --> MySQL
    API -- "Auth Cache / Rate Limit / Refresh Token / PubSub" --> Redis
    API -- "Upload / Promote / Cleanup" --> R2
    API -- "Verify ID Token" --> Google
```

---

## Điểm nhấn kỹ thuật & Tính năng chính

### 1. Xác thực & Bảo mật hiện đại
- **Google OAuth2 + Đa danh tính (`user_identity`)**: Đăng nhập/đăng ký qua Google ID Token (`POST /auth/social/{provider}`), tự sinh `username` duy nhất không trùng lặp.
- **JWT HS512 + Rotating Refresh Token (Redis Lua Script)**:
  - Access Token ngắn hạn (lưu trên RAM phía client), Refresh Token 256-bit băm SHA-256 lưu trên Redis và gắn `HttpOnly` cookie.
  - Xoay vòng nguyên tử bằng Lua script ([`refresh_token.lua`](src/main/resources/refresh_token.lua)) có khoảng ân hạn (`grace period`) cho request song song và tự động thu hồi toàn bộ chuỗi token khi phát hiện tái sử dụng bất hợp pháp.
- **Redis Auth Cache**: `CustomUserDetailsService` đệm quyền & trạng thái tài khoản trên Redis (fallback an toàn sang MySQL khi Redis gián đoạn), sử dụng `TransactionTemplate` đọc ngắn và tự động `evict` sau `afterCommit`.
- **Phân quyền RBAC + Method Security**: Phân tách vai trò (`ADMIN`, `TRANSLATOR`, `USER`) kết hợp kiểm tra quyền sở hữu tài nguyên (`MangaSecurity`, `ChapterSecurity`, `GroupSecurity`).

### 2. Tối ưu hiệu năng Database & Concurrency
- **DTO-based & Interface-based Projections**: Tối ưu toàn bộ luồng đọc (`@Transactional(readOnly = true)`), tách truy vấn phân trang `ManyToMany` thành 1 query DTO Projection + batch `WHERE id IN (...)` nhằm triệt tiêu lỗi N+1, Cartesian Product và in-memory pagination (`HHH90003004`).
- **Write-Behind View Caching**: Chống spam lượt xem 30 phút bằng Redis `SETNX`, cộng dồn trên Redis Hash và định kỳ đồng bộ theo lô (`JdbcTemplate.batchUpdate`) xuống MySQL qua `ViewFlushScheduler`.
- **Rate Limiting phân tán**: Annotation `@RateLimit` + Spring AOP chạy Lua script nguyên tử ([`rate_limit.lua`](src/main/resources/rate_limit.lua)) theo IP hoặc User ID.
- **Kiểm soát đồng thời & Đa tiến trình**: Khoá bi quan (`SELECT ... FOR UPDATE`) khi cấp `SequenceCounter` sinh SEO slug và thao tác nhạy cảm; khoá phân tán `SchedulerLock` trên Redis cho các tác vụ nền.
- **Database Migration chuẩn Production**: Quản lý schema và performance indexes xuyên suốt qua **Flyway** (`V1` → `V5`) với `ddl-auto: validate`.

### 3. Hệ sinh thái Truyện tranh, Cộng đồng & Thông báo Realtime
- **Truyện, Chương & Tìm kiếm**: Hỗ trợ nhiều nhóm cùng dịch 1 bộ truyện, lọc đa tiêu chí (từ khoá, thể loại, trạng thái, sắp xếp), điều hướng chương trước/sau, quản lý bản nháp (`DRAFT`).
- **Tủ truyện & Lịch sử đọc**: Theo dõi truyện (`Bookmark`) và lưu tiến độ đọc (`ReadingHistory`, 1 bản ghi duy nhất cho mỗi cặp `user`–`manga`).
- **Bình luận phân cấp**: Bình luận theo truyện hoặc chương kèm phản hồi (`replies`).
- **Thông báo Realtime (STOMP WebSocket + Redis Pub/Sub)**: Đẩy thông báo chương mới / phản hồi bình luận theo thời gian thực tới client đang kết nối qua `NotificationDispatcher`, `NotificationRedisSubscriber` và `WebSocketSessionRegistry` (xác thực JWT tại STOMP `CONNECT`), chạy trên thread pool giới hạn `notificationExecutor`.
- **Quản trị Nhóm dịch**: Xin tạo nhóm (Admin duyệt), xin gia nhập nhóm (Leader duyệt), trục xuất thành viên, chuyển quyền Leader, xoá mềm nhóm an toàn.

### 4. Pipeline xử lý ảnh & Cloudflare R2
- Chuẩn hoá ảnh sang **WebP** bằng `Thumbnailator` + `webp-imageio`, kiểm tra định dạng và giới hạn `MAX_PIXELS` chống Decompression Bomb.
- Quy trình upload tạm (`tmp/`) → promote khi lưu truyện/chương, kết hợp `StorageCleanup` (`TransactionSynchronizationManager`) tự động dọn file trên R2 sau khi DB commit hoặc rollback, cùng `StorageCleanupScheduler` dọn file mồ côi định kỳ.

---

## Tech Stack

| Nhóm | Công nghệ |
| :--- | :--- |
| **Core** | Java 21, Spring Boot 3.5.14 (Web, Security, Data JPA, Data Redis, WebSocket, Validation, AOP, Actuator) |
| **Database & Migration** | MySQL 8, Flyway (`flyway-core`, `flyway-mysql`), HikariCP |
| **Cache & Realtime** | Redis (Lua Scripting, Pub/Sub, Distributed Lock), STOMP over WebSocket |
| **Auth & Security** | Nimbus JOSE JWT 10.5, Google API Client 2.9.1 |
| **Storage & Media** | Cloudflare R2 (AWS SDK S3 2.29), Thumbnailator 0.4.20, WebP ImageIO 0.1.6 |
| **Utilities & Mapping** | MapStruct 1.6.3, Lombok 1.18.38, Slugify 3.0.7 + ICU4J 75.1 |

---

## Cấu hình biến môi trường

Sao chép [`.env.example`](.env.example) thành `.env` và điền các giá trị tương ứng trước khi chạy:

| Biến môi trường | Mô tả |
| :--- | :--- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Thông tin kết nối MySQL 8 (`utf8mb4`) |
| `DB_POOL_MAX_SIZE`, `DB_POOL_MIN_IDLE` | Cấu hình HikariCP connection pool (mặc định `25` / `5`) |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`, `REDIS_DATABASE` | Thông tin kết nối Redis |
| `CORS_ALLOWED_ORIGINS` | Danh sách origin được phép gọi API (phân tách bằng dấu phẩy) |
| `FORWARD_HEADERS_STRATEGY`, `TRUSTED_PROXY_IP_REGEX` | Cấu hình lấy IP thật phía sau Reverse Proxy (`native` trên production) |
| `SIGNER_KEY` | Khoá bí mật ký JWT HS512 (tối thiểu 64 bytes) |
| `ACCESS_TTL`, `REFRESH_TTL`, `REFRESH_GRACE` | Thời hạn Access Token, Refresh Token và khoảng ân hạn (VD: `15m`, `7d`, `10s`) |
| `COOKIE_SECURE` | Bật cờ `Secure` cho cookie (`true` trên HTTPS, `false` khi chạy local HTTP) |
| `CLOUDFLARE_R2_*` | Access Key, Secret Key, Endpoint URL, Bucket Name và Public CDN URL của R2 |
| `GOOGLE_CLIENT_ID` | Google OAuth 2.0 Web Client ID |
| `ADMIN_EMAIL` | Email Google được tự động gán quyền `ADMIN` khi đăng nhập lần đầu |

---

## Cách chạy dự án

### Yêu cầu
- JDK 21+
- MySQL 8+ (charset `utf8mb4`)
- Redis 7+
- Tài khoản Cloudflare R2 & Google OAuth Client ID

### Lệnh chạy
```bash
# Chạy ứng dụng ở chế độ phát triển
./mvnw spring-boot:run

# Biên dịch kiểm tra lỗi
./mvnw clean compile

# Chạy unit tests
./mvnw test

# Đóng gói file JAR
./mvnw clean package
```

*(Trên Windows PowerShell, thay `./mvnw` bằng `.\mvnw.cmd`)*

Base URL mặc định tại local: `http://localhost:8080/mymangaapp`  
WebSocket STOMP endpoint: `ws://localhost:8080/mymangaapp/ws`

### Lưu ý khi chạy Production
- Chạy với `SPRING_PROFILES_ACTIVE=prod` (bật `flyway`, `ddl-auto: validate`, `show-sql: false`, `cookie.secure: true`).
- Khi đặt sau Reverse Proxy (Nginx/Cloudflare/PaaS), thiết lập `FORWARD_HEADERS_STRATEGY=native` và `TRUSTED_PROXY_IP_REGEX` khớp dải IP proxy đáng tin cậy.

---

## Cấu trúc thư mục

```text
src/main/java/com/example/mymangaapp/mymangaapp/
├── annotation/       @RateLimit
├── aop/              RateLimitAspect
├── configuration/    AsyncConfig, InitApplicationConfig
├── constant/         RoleConstants, SequenceCounterConstants
├── controller/       REST Controllers (17 controllers theo từng domain)
├── dto/              Request/Response DTOs
├── entity/           JPA Entities (kế thừa BaseEntity)
├── enums/            Domain Enums
├── event/            NotificationEvent
├── exception/        AppException, ResponseCode, GlobalExceptionHandler
├── mapper/           MapStruct Mappers
├── repository/       Spring Data JPA Repositories & Interface Projections
├── scheduler/        ViewFlushScheduler, StorageCleanupScheduler, NotificationCleanupScheduler, SchedulerLock
├── security/         SecurityConfig, JwtAuthenticationFilter, CustomUserDetailsService,
│                     WebSocketConfig, WebSocketAuthChannelInterceptor, WebSocketSessionRegistry, ...
├── service/          Business Logic Services (auth/, notification/, storage/, ...)
└── utils/            HttpUtils, PaginationUtils, SlugUtils, StorageKeysUtils, UsernameGenerator, UUIDUtils

src/main/resources/
├── application.yaml / application-dev.yaml / application-prod.yaml
├── rate_limit.lua / refresh_token.lua
└── db/migration/     V1__init_schema.sql .. V5__performance_indexes.sql
```
