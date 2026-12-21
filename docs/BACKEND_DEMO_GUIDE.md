# Tài Liệu Tổng Hợp Backend — Idempotent Payment & Invoice Webhook Engine (EasyBooks Billing)

> **Phạm vi tài liệu:** Chỉ mô tả kiến trúc, nghiệp vụ, API và các bài toán kỹ thuật ở **Backend (`backend/`)** dùng để thuyết trình, demo và trả lời vấn đáp kỹ thuật.

---

## 1. Giới Thiệu Tổng Quan (Elevator Pitch)

**Idempotent Payment & Invoice Webhook Engine** là hệ thống Backend xử lý thanh toán và gạch nợ hóa đơn tự động theo kiến trúc **Event-Driven / Asynchronous Processing**, lấy ngữ cảnh thực tế từ việc đăng ký và thanh toán các gói dịch vụ phần mềm kế toán **EasyBooks (Softdreams)** qua cổng thanh toán trung gian (**SePay**, **PayOS**).

### Hệ thống giải quyết vấn đề gì?
Trong thực tế tích hợp cổng thanh toán qua Webhook:
1. Cổng thanh toán có thể gửi **trùng cùng 1 sự kiện nhiều lần** (do timeout/retry phía đối tác hoặc nhiều request đến cùng lúc).
2. Kẻ xấu có thể **giả mạo request** hoặc **bắt gói tin cũ bắn lại (Replay Attack)**.
3. Nếu xử lý gạch nợ đồng bộ ngay trong HTTP request, lưu lượng lớn sẽ làm nghẽn kết nối DB và chậm phản hồi khiến đối tác retry liên tục.
4. Nhiều thanh toán song song vào cùng 1 hóa đơn (hoặc thanh toán nhiều đợt) dễ gây **sai lệch số tiền (Lost Update / làm tròn số thực)**.
5. Dashboard vận hành và cổng khách hàng cần **xác thực mạnh, phân quyền chặt chẽ (`RBAC`) và chống truy cập chéo dữ liệu (`IDOR`)**.

### Tech Stack Backend
- **Ngôn ngữ & Framework:** Java 21, Spring Boot `3.4.3`
- **Bảo mật:** Spring Security, JJWT `0.12.6` (HS256), HMAC-SHA256, BCrypt
- **Lưu trữ & Migration:** MySQL 8.x, Spring Data JPA / Hibernate (`ddl-auto: validate`, `open-in-view: false`), Flyway (`V1` → `V3`)
- **Cache & Lock phân tán:** Redis 7 (`redis:7-alpine` qua `StringRedisTemplate`)
- **Background Job / Retry / DLQ:** JobRunr `7.3.2` (4 worker threads, tích hợp Dashboard tại port `8000`)
- **Tài liệu API:** Springdoc OpenAPI / Swagger UI `2.8.5`
- **Kiểm thử:** JUnit 5, Mockito, MockMvc, H2 (test), k6 load test script

---

## 2. Kiến Trúc Tổng Thể Backend

### 2.1. Sơ đồ luồng tổng quát

```mermaid
flowchart LR
    GW["Payment Gateway<br/>(SePay / PayOS)"] -->|"POST /api/v1/webhooks/{provider}<br/>HMAC-SHA256 + Timestamp"| SEC["WebhookSecurityService<br/>(Verify ±300s & HMAC)"]
    SEC -->|"Hợp lệ"| IDEMP["WebhookIdempotencyService<br/>Lớp 1: Redis SETNX (TTL 24h + Jitter)"]
    IDEMP -->|"Chưa tồn tại"| DB_EVT[("MySQL: webhook_events<br/>Lớp 2: UNIQUE(provider, event_id)<br/>status = PENDING")]
    IDEMP -->|"Trùng"| ACK_DUP["202 DUPLICATE_IGNORED"]
    DB_EVT -->|"Enqueue"| JR["JobRunr Background Worker<br/>(4 workers, max 5 retries)"]
    JR -->|"TX1: PROCESSING -> TX2: Settle"| SETTLE["WebhookProcessingService<br/>BigDecimal + @Version + Ledger"]
    SETTLE -->|"Thành công"| DONE[("PROCESSED + payment_transactions<br/>+ invoices (PARTIAL/PAID)")]
    SETTLE -->|"Lỗi nghiệp vụ<br/>(NonRetryable)"| DLQ[("DEAD_LETTER")]

    CLIENT["Client / Customer / Admin"] -->|"Bearer JWT"| JWT["JwtAuthenticationFilter<br/>(Verify JJWT + Redis Blacklist)"]
    JWT --> RBAC["SecurityConfig + @PreAuthorize<br/>(ROLE_USER vs ROLE_ADMIN)"]
    RBAC --> API["Controllers:<br/>Auth / Checkout / Invoice / Admin / Simulator"]
```

### 2.2. Tổ chức phân tầng (Clean 3-Tier Architecture)
Mã nguồn trong `backend/src/main/java/com/Minh/backend/` tuân thủ tách tầng chặt chẽ:
- `config/`: Cấu hình Spring Security, CORS, OpenAPI Bearer Auth, Clock UTC, Properties (`JwtProperties`, `WebhookProperties`), `AdminDataInitializer`.
- `security/`: `JwtAuthenticationFilter`, `RestAuthenticationEntryPoint` (`401`), `RestAccessDeniedHandler` (`403`).
- `controller/`: Chỉ nhận request, validate DTO (`@Valid`), check `Authentication` / `@PreAuthorize` và gọi Service interface; không chứa business logic và không gọi trực tiếp Repository.
- `service/` & `service/impl/`: Chứa toàn bộ nghiệp vụ, kiểm soát transaction (`@Transactional`, `TransactionTemplate`) và chống IDOR.
- `repository/` & `repository/impl/`: Spring Data JPA + Custom Repository (`WebhookEventRepositoryCustomImpl` dùng `EntityManager`).
- `entity/`, `dto/`, `mapper/`, `exception/`, `util/`: Tách biệt Entity DB với DTO API; `GlobalExceptionHandler` (`@RestControllerAdvice`) chuẩn hóa toàn bộ lỗi về `ApiResponse<Void>`.

---

## 3. Cấu Trúc Database (MySQL 8.x + Flyway)

Hệ thống quản lý schema bằng Flyway (`backend/src/main/resources/db/migration/`):
- `V1__init_schema.sql`: Tạo `invoices`, `webhook_events`, `payment_transactions`.
- `V2__add_users.sql`: Tạo `users`, `refresh_tokens`.
- `V3__add_invoice_owner_and_package.sql`: Bổ sung `user_id`, `service_package_code`, `service_package_name` vào `invoices`.

| Bảng | Vai trò chính | Ràng buộc / Điểm thiết kế quan trọng |
|---|---|---|
| **`users`** | Tài khoản vận hành (`ROLE_ADMIN`) & khách hàng (`ROLE_USER`) | `UNIQUE(username)`, mật khẩu mã hóa `BCrypt`, cờ `enabled`. |
| **`refresh_tokens`** | Quản lý vòng đời Refresh Token | Lưu **SHA-256 hex** (`token_hash` UNIQUE), `family_id` để phát hiện tái sử dụng (Reuse Detection), `revoked`, `replaced_by_token_id`. |
| **`invoices`** | Hóa đơn đăng ký gói EasyBooks hoặc hóa đơn mẫu | Dùng `DECIMAL(18,2)` (`total_amount`, `paid_amount`, `overpaid_amount`), `status` (`UNPAID` \| `PARTIAL` \| `PAID` \| `CANCELLED`), cột `version` cho **Optimistic Lock**, `user_id` nullable (tương thích dữ liệu Admin/k6). |
| **`webhook_events`** | **Inbox & Audit Log** mọi webhook hợp lệ nhận từ đối tác | `UNIQUE(provider, event_id)` (Idempotency Lớp 2), lưu `raw_payload` dạng `JSON`, `status` (`PENDING` \| `PROCESSING` \| `PROCESSED` \| `DEAD_LETTER`), `retry_count`, `error_message`, `job_id`. |
| **`payment_transactions`** | **Sổ cái tài chính** ghi nhận từng lần gạch nợ thành công | `UNIQUE(webhook_event_id)` đảm bảo 1 webhook chỉ tạo tối đa 1 giao dịch gạch nợ; hỗ trợ 1 hóa đơn có nhiều giao dịch (`PARTIAL` → `PAID`). |

> **Ghi chú phân biệt khi demo:** `webhook_events` là **bảng log/hàng đợi kỹ thuật** (chứa cả event lỗi `DEAD_LETTER`, chưa chắc có hóa đơn tồn tại), còn `payment_transactions` là **sổ cái kế toán** chỉ ghi nhận khi tiền đã cộng thành công vào `invoices`.

---

## 4. Tổng Hợp Chức Năng & API Endpoints

Mọi API đều trả về envelope chuẩn `ApiResponse<T>` gồm `{ status, message, data, timestamp, errors }`.

### 4.1. Nhóm Public & Hạ tầng (`permitAll`)
| Method & Endpoint | Mô tả |
|---|---|
| `GET /api/v1/health` | Kiểm tra sức khỏe service (`status: UP`, `version`). |
| `GET /swagger-ui.html`, `/v3/api-docs` | Tài liệu OpenAPI 3 tương tác (hỗ trợ nhập Bearer JWT để test trực tiếp). |
| `POST /api/v1/auth/login` | Đăng nhập bằng `username`/`password` → trả về cặp JWT `accessToken` + opaque `refreshToken`. |
| `POST /api/v1/auth/register` | Đăng ký tài khoản khách hàng mới (gán cứng `ROLE_USER`, trả `409 Conflict` nếu trùng username), cấp ngay cặp token (`201 Created`). |
| `POST /api/v1/auth/refresh` | Xoay vòng Refresh Token (**Rotation** + **Reuse Detection**). |
| `POST /api/v1/webhooks/{provider}` | Cổng tiếp nhận Webhook thật từ `sepay` / `payos` (bảo vệ bằng `X-Event-Id`, `X-Timestamp`, `X-Signature`). Trả `202 Accepted` cho cả `ACCEPTED` và `DUPLICATE_IGNORED`. |

> **Tài khoản seed sẵn khi khởi động (`AdminDataInitializer`):**
> - Admin: `admin` / `Admin@123` (`ROLE_ADMIN`)
> - Khách hàng mẫu: `user` / `User@123` (`ROLE_USER`)

### 4.2. Nhóm Phiên Đăng Nhập (Authenticated: `USER` & `ADMIN`)
| Method & Endpoint | Mô tả |
|---|---|
| `GET /api/v1/auth/me` | Lấy hồ sơ user đang đăng nhập từ `SecurityContext`. |
| `POST /api/v1/auth/logout` | Blacklist `jti` Access Token hiện tại lên Redis + thu hồi family của Refresh Token trong MySQL. |
| `POST /api/v1/auth/revoke-all` | Thu hồi toàn bộ Refresh Token của user hiện tại trên mọi thiết bị + blacklist Access Token hiện tại. |

### 4.3. Nhóm Khách Hàng EasyBooks & Hóa Đơn (`hasAnyRole('USER', 'ADMIN')`)
| Method & Endpoint | Mô tả & Quy tắc phân quyền |
|---|---|
| `GET /api/v1/packages` | Lấy danh mục 4 gói EasyBooks cố định (`EasyBooksPackage` enum): `EASYBOOKS_HKD` (500k), `EASYBOOKS_STARTER` (1.5M), `EASYBOOKS_PRO` (3M), `EASYBOOKS_ENTERPRISE` (6M). |
| `POST /api/v1/checkout/orders` | Chọn `packageCode` để tạo hóa đơn `UNPAID` (`EB-xxxxxxxx`). Giá lấy từ Backend (chống sửa giá từ client), gắn `user_id` của người tạo. |
| `POST /api/v1/checkout/orders/{id}/pay` | **Mock Payment Gateway:** Check quyền sở hữu hóa đơn (`403` nếu `ROLE_USER` thanh toán đơn người khác) → tạo `eventId`, payload JSON, ký **HMAC-SHA256** → gọi `webhookIngestionService.ingest(...)` để chạy full pipeline webhook thật (`202 Accepted`). Hỗ trợ trả đủ phần còn lại hoặc nhập `amount` trả 1 phần để test `PARTIAL`. |
| `GET /api/v1/invoices` | Danh sách hóa đơn phân trang, lọc theo `status`. `ROLE_ADMIN` xem toàn bộ; `ROLE_USER` chỉ thấy hóa đơn của chính mình. |
| `GET /api/v1/invoices/{id}/transactions` | Xem lịch sử gạch nợ (`payment_transactions`) của 1 hóa đơn (có kiểm tra quyền sở hữu chống IDOR). |
| `PATCH /api/v1/invoices/{id}/cancel` | Hủy hóa đơn đang `UNPAID` → `CANCELLED` (có kiểm tra quyền sở hữu). |

### 4.4. Nhóm Vận Hành & Giả Lập Admin (`hasRole('ADMIN')`)
*(Bảo vệ đồng thời bằng `SecurityConfig` và `@PreAuthorize("hasRole('ADMIN')")` — nếu `ROLE_USER` gọi sẽ bị trả `403 Forbidden`)*

| Method & Endpoint | Mô tả |
|---|---|
| `POST /api/v1/invoices` | Tạo hóa đơn mẫu tùy ý (dùng cho Admin test hoặc `k6` benchmark). |
| `POST /api/v1/simulator/sign-and-send` | **Dev HMAC Simulator:** Giả lập ký HMAC-SHA256 và bắn `sendCount` lần (1..5) cùng `eventId` vào `WebhookIngestionService`; hỗ trợ cờ `invalidSignature` (test `401`) và `expiredTimestamp` (test `401`). |
| `GET /api/v1/admin/summary` | Thống kê KPI tổng hợp: số lượng hóa đơn theo trạng thái, tổng tiền đã thu/trả thừa, tổng `webhook_events` (`PROCESSED` / `DEAD_LETTER` / `PENDING`). |
| `GET /api/v1/admin/webhooks` | Tìm kiếm động audit log `webhook_events` theo nhiều tiêu chí (`status`, `provider`, `eventId`, `fromDate`, `toDate`, sort, pagination). |
| `POST /api/v1/admin/webhooks/{id}/replay` | Kích hoạt chạy lại thủ công sự kiện đang `DEAD_LETTER` → reset `PENDING`, `retryCount = 0` và đưa lại vào hàng đợi JobRunr (`202 Accepted`). |

---

## 5. Các Bài Toán Kỹ Thuật Cốt Lõi Áp Dụng Trong Dự Án

Đây là phần quan trọng nhất khi trình bày hoặc trả lời phỏng vấn về chiều sâu Backend:

### Bài toán 1: Xác thực & Chống giả mạo Webhook (`WebhookSecurityServiceImpl` + `HmacSignatureUtil`)
- **Chống sửa payload:** Chữ ký `X-Signature` được tính theo công thức `HMAC_SHA256("{X-Timestamp}.{rawBody}", secretKey)` trên chuỗi `rawBody` gốc (không parse-lại JSON tránh sai khác dấu cách/thứ tự key).
- **Chống Timing Attack:** So sánh chữ ký bằng `MessageDigest.isEqual(...)` (constant-time comparison), không dùng `String.equals()`.
- **Chống Replay Attack:** Bắt buộc header `X-Timestamp` (Unix epoch seconds) nằm trong cửa sổ dung sai `±300 giây` (`app.webhook.timestamp-tolerance-seconds`).
- **Thứ tự thực thi:** Xác thực bảo mật chạy **trước** bước ghi Redis/DB để request giả mạo không làm rác cache và database.

### Bài toán 2: Chống trùng lặp 3 tầng (Multi-Layer Idempotency)
1. **Lớp 1 — Fast Gate Redis (`WebhookIdempotencyServiceImpl`):**
   - Dùng `SETNX` (`setIfAbsent`) key `webhook:idemp:{PROVIDER}:{eventId}` với TTL **24 giờ + Random Jitter (`0..3600s`)**.
   - Random Jitter chỉ cộng thêm vào TTL gốc (`24h` → `24h..25h`) để giữ nguyên SLA tối thiểu 24 giờ, đồng thời rải đều thời điểm hết hạn key giúp chống **Cache Avalanche (tuyết lở)** khi có đột biến lưu lượng webhook.
   - Request trùng bị chặn ở bộ nhớ với độ phức tạp $O(1)$ và trả `202 DUPLICATE_IGNORED` mà không chạm MySQL.
   - **Fault Tolerance:** Nếu Redis tạm gián đoạn (`DataAccessException`), hệ thống log warning và **fail-open** nhường Lớp 2 MySQL xử lý thay vì làm sập cổng nhận tiền. Nếu bước `INSERT` DB lỗi kỹ thuật sau khi chiếm lock Redis, hệ thống gọi `releaseLock(...)` để đối tác có thể retry lại.
2. **Lớp 2 — Chốt chặn DB Ingestion (`WebhookIngestionServiceImpl`):**
   - Thực thi `saveAndFlush()` vào `webhook_events` với ràng buộc `UNIQUE(provider, event_id)`. Nếu 2 request lọt qua Lớp 1 cùng mili-giây hoặc khi key Redis đã hết hạn sau 24h, MySQL ném `DataIntegrityViolationException` → bắt lại và vẫn trả `202 DUPLICATE_IGNORED`.
3. **Lớp 3 — Chốt chặn Worker (`WebhookProcessingServiceImpl`):**
   - Trước khi cộng tiền, kiểm tra `existsByWebhookEventId(webhookEventId)` kết hợp ràng buộc `UNIQUE(webhook_event_id)` trên bảng `payment_transactions` → đảm bảo dù JobRunr chạy lại job vì sự cố vẫn **không bao giờ cộng tiền 2 lần**.

### Bài toán 3: Xử lý Bất đồng bộ, Retry & Dead-Letter Queue (`WebhookProcessingServiceImpl`)
- Endpoint nhận webhook chỉ làm 3 việc nhẹ (Verify → Lock → Save `PENDING` + Enqueue JobRunr) rồi trả `202 Accepted` ngay.
- **Tách 3 Transaction (`TransactionTemplate`) trong Worker để kiểm soát chính xác Retry vs DLQ:**
  - **TX1:** Đánh dấu `PROCESSING` (bỏ qua nếu đã `PROCESSED`).
  - **TX2:** Gạch nợ nguyên tử (`Invoice` + `PaymentTransaction` + đánh dấu `PROCESSED`). Nếu lỗi, TX2 rollback sạch sẽ.
  - **TX3 (Xử lý ngoại lệ):**
    - Lỗi nghiệp vụ không thể tự khỏi (`NonRetryableWebhookException`: không tìm thấy hóa đơn, hóa đơn đã `CANCELLED`, payload thiếu trường/số tiền `<= 0`) → Chuyển thẳng sang `DEAD_LETTER` và **return không ném exception** (tránh JobRunr retry vô ích).
    - Lỗi tạm thời (`RuntimeException` như `OptimisticLockingFailureException` hoặc rớt kết nối DB) → Tăng `retryCount` rồi **rethrow** để JobRunr tự động retry theo **Exponential Backoff** (tối đa **5 lần**; vượt quá 5 lần sẽ đưa vào `DEAD_LETTER`).
- Hỗ trợ **Manual Replay** qua `POST /api/v1/admin/webhooks/{id}/replay` sau khi Admin xử lý xong nguyên nhân nghiệp vụ.

### Bài toán 4: Tính toán Tiền tệ & Chống Lost Update khi Ghi Đồng Thời
- Mọi tính toán tiền dùng `BigDecimal` với `scale = 2`, `RoundingMode.HALF_UP` (không dùng `double`/`float`).
- Hỗ trợ đầy đủ 3 kịch bản gạch nợ: thanh toán thiếu (`PARTIAL`), thanh toán đủ (`PAID`), và thanh toán dư (`PAID` + ghi nhận phần dư vào `overpaidAmount`).
- Entity `Invoice` gắn `@Version` (JPA Optimistic Locking) và gọi `saveAndFlush(invoice)` ngay trong TX2. Nếu 2 webhook khác `eventId` cùng gạch nợ 1 hóa đơn tại 1 thời điểm, thread đến sau gặp `OptimisticLockingFailureException` → JobRunr tự retry trên dữ liệu mới nhất, đảm bảo `paidAmount` luôn chính xác.

### Bài toán 5: Xác thực JWT Stateless, Refresh Token Rotation & Instant Revocation
- **Access Token ngắn hạn (15 phút / `900s`):** Ký `HS256`, mang `jti` (UUID), `sub` (`username`), `role`.
- **Refresh Token Rotation & Reuse Detection (`AuthServiceImpl`):**
  - Refresh token là chuỗi ngẫu nhiên opaque, lưu bản băm **SHA-256** vào `refresh_tokens` gắn với một `familyId`.
  - Mỗi lần gọi `/auth/refresh`, token cũ bị đánh dấu `revoked = true` (`replacedByTokenId` trỏ tới token mới) và cấp cặp token mới trong cùng `familyId`.
  - **Reuse Detection:** Nếu ai đó gửi lại một refresh token đã từng bị thu hồi (`revoked == true`), hệ thống kết luận token bị rò rỉ → chạy một transaction độc lập qua `TransactionTemplate` để **thu hồi toàn bộ các token trong `familyId` đó** trước khi ném `401 Unauthorized` (tránh trường hợp `@Transactional` rollback mất lệnh thu hồi khi throw `RuntimeException`).
- **Thu hồi tức thì (`TokenRevocationServiceImpl`):**
  - Khi `/logout` hoặc `/revoke-all`, `jti` của Access Token hiện tại được đưa vào Redis Blacklist (`auth:blacklist:{jti}`) với **TTL bằng đúng thời gian sống còn lại** của token đó → token bị vô hiệu hóa ngay lập tức mà không giữ state dài hạn trong Redis.
- **RBAC 2 lớp + Anti-IDOR:**
  - `SecurityConfig` phân tách URL + `@EnableMethodSecurity` (`@PreAuthorize` trên từng Controller).
  - Tầng Service kiểm tra quyền sở hữu tài nguyên (`assertOwnerOrAdmin`) để `ROLE_USER` không xem/hủy/thanh toán được hóa đơn của user khác (`403 Forbidden`).

### Bài toán 6: Dynamic Search Tối Ưu Index (`WebhookEventRepositoryCustomImpl`)
- Không dùng native string concatenation hay `LIKE '%...%'` bừa bãi gây full-table scan.
- Tự dựng JPQL qua `EntityManager` (`TypedQuery`):
  - Chỉ nối mệnh đề `WHERE` khi bộ lọc (`status`, `provider`, `eventId`, `fromDate`, `toDate`) thực sự có giá trị để tận dụng Index `idx_webhook_status_created` và `uk_webhook_provider_event`.
  - Bind tham số qua `:param` chống SQL Injection.
  - Whitelist các trường được phép sort (`ALLOWED_SORT_FIELDS`) và tách riêng `countQuery` với `dataQuery`.

---

## 6. Kịch Bản Demo Backend Trực Tiếp (Swagger UI & k6)

### Chuẩn bị hạ tầng trước khi demo
1. Bật Redis Docker: `docker compose up -d` (kiểm tra port `6379`).
2. Đảm bảo MySQL đang chạy tại `localhost:3306` (`application.yml` có `createDatabaseIfNotExist=true`, Flyway tự chạy `V1` → `V3`).
3. Chạy Backend (`./mvnw spring-boot:run` hoặc qua IDE) → kiểm tra 2 endpoint quan sát:
   - Swagger UI: `http://localhost:8080/swagger-ui.html`
   - JobRunr Dashboard: `http://localhost:8000`

### Trình tự demo gợi ý (10–15 phút)
1. **Bước 1 — Auth & RBAC (`Auth`):**
   - Gọi `POST /api/v1/auth/register` tạo tài khoản khách hàng mới (hoặc `POST /api/v1/auth/login` với `user` / `User@123`).
   - Dán `accessToken` vào nút **Authorize** trên Swagger UI.
   - Thử gọi `GET /api/v1/admin/webhooks` bằng token `ROLE_USER` → hệ thống trả **`403 Forbidden`** (chứng minh RBAC).
2. **Bước 2 — Luồng Khách hàng EasyBooks & Mock Webhook Settlement (`EasyBooks Checkout`):**
   - Gọi `GET /api/v1/packages` xem 4 gói EasyBooks.
   - Gọi `POST /api/v1/checkout/orders` (`packageCode: "EASYBOOKS_PRO"`) → nhận hóa đơn `EB-...` trạng thái `UNPAID` (`3,000,000`).
   - Gọi `POST /api/v1/checkout/orders/{id}/pay` với `provider: "SEPAY"`, `amount: 1000000` → trả `202 Accepted` (Mock Gateway tự ký HMAC và đẩy vào pipeline).
   - Gọi `GET /api/v1/invoices` → thấy hóa đơn chuyển sang **`PARTIAL`** (`paidAmount = 1,000,000`).
   - Gọi `pay` lần 2 (bỏ trống `amount` để trả nốt 2,000,000) → hóa đơn chuyển **`PAID`**, gọi `GET /api/v1/invoices/{id}/transactions` thấy **2 dòng sổ cái** rõ ràng; mở `http://localhost:8000` xem JobRunr đã xử lý xong.
3. **Bước 3 — Luồng Admin Simulator, Idempotency & Dead-Letter Replay (`Admin`):**
   - Đăng nhập lại bằng `admin` / `Admin@123`, cập nhật **Authorize**.
   - Dùng `POST /api/v1/invoices` tạo hóa đơn mẫu `INV-DEMO-01`.
   - Dùng `POST /api/v1/simulator/sign-and-send`:
     - Bật `sendCount: 3` cùng `eventId` → thấy lần 1 `202 ACCEPTED`, lần 2 & 3 bị chặn ngay thành `202 DUPLICATE_IGNORED`.
     - Bật `invalidSignature: true` hoặc `expiredTimestamp: true` → trả `401 Unauthorized`.
     - Bắn vào `invoiceCode: "INV-MISSING"` → `202 ACCEPTED`, kiểm tra `GET /api/v1/admin/webhooks?status=DEAD_LETTER` thấy rơi vào `DEAD_LETTER`. Tạo hóa đơn `INV-MISSING` rồi bấm `POST /api/v1/admin/webhooks/{id}/replay` → tự gạch nợ thành `PROCESSED`.
4. **Bước 4 — Token Rotation & Revocation:**
   - Gọi `POST /api/v1/auth/refresh` lấy `refreshToken` mới → gọi lại đúng `refreshToken` cũ lần nữa → nhận `401` (Reuse Detection đã thu hồi cả family).
   - Gọi `POST /api/v1/auth/logout` → dùng lại `accessToken` vừa logout gọi `GET /api/v1/auth/me` → nhận `401` ngay lập tức (Redis JTI Blacklist).
5. **Bước 5 — Load Test chịu tải (tuỳ chọn):**
   - Chạy `k6 run k6/webhook-load-test.js` (`100 VUs`, `30s`, gồm 30% request trùng để benchmark độ trễ p95 < 30ms và tỷ lệ lỗi < 1%).

---

## 7. Chủ Động Trả Lời Khi Được Hỏi Sâu (Known Trade-offs & Roadmap)

Để chứng minh tư duy hệ thống khi vấn đáp, bạn có thể nhắc tới 4 điểm cải tiến concurrency đã được phân tích sẵn trong [`docs/RACE_CONDITION_ANALYSIS.md`](./RACE_CONDITION_ANALYSIS.md) (chưa sửa trong bản demo):
1. **Race `jobId` vs Worker:** Trong `WebhookIngestionServiceImpl`, việc cập nhật `jobId` sau `jobScheduler.enqueue` bằng `save(event)` có thể ghi đè ngược `status` nếu Worker chạy cực nhanh. *Hướng sửa:* Update cục bộ mỗi cột `job_id` bằng `@Modifying @Query` hoặc tạo sẵn `UUID` trước khi lưu `PENDING`.
2. **Replay Concurrency:** Hai Admin cùng bấm Replay một event `DEAD_LETTER` cùng lúc. *Hướng sửa:* Dùng conditional update nguyên tử ở DB (`WHERE id = :id AND status = 'DEAD_LETTER'`) và enqueue JobRunr **sau khi commit** (`TransactionSynchronization.afterCommit`).
3. **Outbox Gap:** Nếu DB đã commit `PENDING` nhưng Redis/JobRunr rớt đúng lúc `enqueue`, bản ghi có thể nằm chờ `PENDING`. *Hướng sửa:* Bổ sung scheduled sweeper job quét các event `PENDING` quá N phút để enqueue lại.
4. **Duplicate `invoiceCode` race:** Bắt `DataIntegrityViolationException` trong `createInvoice` để trả `400` đồng nhất khi 2 request tạo cùng mã hóa đơn trong cùng 1 ms.
