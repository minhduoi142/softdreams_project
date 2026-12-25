# Kịch Bản Demo Tuần Tự & Bộ Câu Hỏi Check Code Backend (BE Only)

> **Mục đích:** Tài liệu cầm tay khi lên demo và trả lời vấn đáp kỹ thuật / check code cho phần **Backend (`backend/`)** của dự án **Idempotent Payment & Invoice Webhook Engine (EasyBooks Billing)**.

---

## PHẦN 1: CHECKLIST CHUẨN BỊ TRƯỚC KHI LÊN DEMO (3–5 PHÚT)

### 1.1. Khởi động hạ tầng & Service
1. **Bật Redis Docker:**
   ```powershell
   docker compose up -d
   docker ps
   ```
   Kiểm tra container `webhook-engine-redis` (`redis:7-alpine`) đang `Up` ở cổng `6379`.
2. **Kiểm tra MySQL Local:** Đảm bảo MySQL 8 đang chạy tại `localhost:3306` (cấu hình trong `application.yml` có `createDatabaseIfNotExist=true`, Flyway tự chạy `V1` → `V3`).
3. **Chạy Backend:**
   ```powershell
   cd backend
   ./mvnw spring-boot:run
   ```
   *(Hoặc Run `BackendApplication` trong IntelliJ)*.
   Khi khởi động thành công, log sẽ hiện đã seed 2 tài khoản mặc định từ `AdminDataInitializer`:
   - `admin` / `Admin@123` (`ROLE_ADMIN`)
   - `user` / `User@123` (`ROLE_USER`)
4. **Chạy trước test chứng minh chất lượng (tùy chọn mở sẵn kết quả):**
   - Backend test suite: `70/70` tests pass (`mvn test`).

### 1.2. Các cửa sổ nên mở sẵn trước khi trình bày
- **Tab 1 — Swagger UI:** `http://localhost:8080/swagger-ui.html` (thực hành demo API trực tiếp).
- **Tab 2 — JobRunr Dashboard:** `http://localhost:8000` (show queue job, worker, retry & history).
- **Cửa sổ 3 — IDE (IntelliJ):** Mở sẵn 5 file code cốt lõi để chuyển qua giải thích ngay khi bị hỏi check code:
  1. `WebhookIngestionServiceImpl.java`
  2. `WebhookSecurityServiceImpl.java` + `HmacSignatureUtil.java`
  3. `WebhookIdempotencyServiceImpl.java`
  4. `WebhookProcessingServiceImpl.java`
  5. `AuthServiceImpl.java` + `SecurityConfig.java`

---

## PHẦN 2: KỊCH BẢN DEMO TUẦN TỰ TỪ ĐẦU ĐẾN KẾT THÚC (12–15 PHÚT)

### Bước 1 — Mở đầu & Giới thiệu Kiến trúc Backend (1–2 phút)
- **Lời dẫn:**
  > *"Đây là hệ thống Backend xử lý tiếp nhận Webhook thanh toán và gạch nợ hóa đơn tự động theo kiến trúc bất đồng bộ (Event-Driven), lấy nghiệp vụ đăng ký các gói phần mềm kế toán EasyBooks của Softdreams qua cổng SePay / PayOS."*
- Mở **Swagger UI (`http://localhost:8080/swagger-ui.html`)** và **JobRunr (`http://localhost:8000`)** cho người nghe thấy cấu trúc API phân theo tag (`Authentication`, `EasyBooks Checkout`, `Invoices`, `Webhook Ingestion`, `Webhook Simulator`, `Webhook Admin`).
- Gọi nhanh `GET /api/v1/health` → `200 OK`, giới thiệu chuẩn response thống nhất `ApiResponse<T>` (`status`, `message`, `data`, `timestamp`, `errors`).

---

### Bước 2 — Demo Luồng Khách Hàng EasyBooks & RBAC (`ROLE_USER`) (3 phút)
1. **Đăng ký mới hoặc Đăng nhập User:**
   - Gọi `POST /api/v1/auth/register` với body mới (hoặc `POST /api/v1/auth/login` với `user` / `User@123`).
   - Copy `data.accessToken` → bấm nút **Authorize** góc trên Swagger UI → dán vào `BearerAuth`.
2. **Chứng minh phân quyền RBAC (`403 Forbidden`):**
   - Dùng chính token `ROLE_USER` thử gọi `GET /api/v1/admin/webhooks` hoặc `POST /api/v1/invoices`.
   - **Kết quả kỳ vọng:** Hệ thống chặn ngay trả về **`403 Forbidden`** (`"Forbidden: insufficient permissions"`).
3. **Xem danh mục gói EasyBooks & Đặt mua:**
   - Gọi `GET /api/v1/packages` → trả về 4 gói chuẩn giá từ Backend (`EASYBOOKS_HKD` 500k, `EASYBOOKS_STARTER` 1.5M, `EASYBOOKS_PRO` 3M, `EASYBOOKS_ENTERPRISE` 6M).
   - Gọi `POST /api/v1/checkout/orders` với:
     ```json
     {
       "packageCode": "EASYBOOKS_PRO",
       "customerName": "Cong ty TNHH Demo Softdreams"
     }
     ```
   - **Kết quả:** `201 Created`, sinh mã `EB-...`, `totalAmount = 3000000.00`, `status = UNPAID`, tự gắn `ownerUsername = user`. *(Ghi lại `id` của hóa đơn vừa tạo)*.
4. **Thanh toán 2 đợt qua Mock Payment Gateway (`PARTIAL` → `PAID`):**
   - **Đợt 1 (Thanh toán thiếu 1.000.000đ):** Gọi `POST /api/v1/checkout/orders/{id}/pay`:
     ```json
     {
       "provider": "SEPAY",
       "amount": 1000000
     }
     ```
     → Trả ngay **`202 Accepted`** kèm `eventId` (`evt_eb_...`) và `ackStatus: ACCEPTED`. Giải thích: *Endpoint này đóng vai trò cổng thanh toán bên thứ 3, tự ký HMAC-SHA256 và đẩy vào đúng pipeline `WebhookIngestionService`, KHÔNG cộng tiền trực tiếp.*
   - Gọi `GET /api/v1/invoices` → thấy hóa đơn đã tự chuyển sang **`PARTIAL`**, `paidAmount = 1000000.00`.
   - **Đợt 2 (Thanh toán nốt phần còn lại):** Gọi `POST /api/v1/checkout/orders/{id}/pay` chỉ truyền `{ "provider": "PAYOS" }` (bỏ trống `amount` → Backend tự lấy phần còn lại `2,000,000`).
   - Gọi `GET /api/v1/invoices` → trạng thái chuyển **`PAID`**, `paidAmount = 3000000.00`.
   - Gọi `GET /api/v1/invoices/{id}/transactions` → show sổ cái `payment_transactions` có **2 giao dịch** (`SEPAY` 1M + `PAYOS` 2M) với `balanceAfter` tăng dần `1,000,000` → `3,000,000`.
   - Chuyển qua tab **JobRunr (`localhost:8000`)** → tab *Succeeded Jobs* chỉ cho xem 2 job gạch nợ đã chạy nền xong.

---

### Bước 3 — Demo Luồng Admin: Simulator, Chống Trùng Lặp, Bảo mật HMAC & Replay DLQ (4–5 phút)
1. **Đổi sang quyền Admin:**
   - Gọi `POST /api/v1/auth/login` với `admin` / `Admin@123`.
   - Cập nhật lại `accessToken` vào nút **Authorize** trên Swagger UI.
2. **Tạo hóa đơn mẫu & Test Thanh toán dư (Overpaid):**
   - Gọi `POST /api/v1/invoices` tạo `INV-DEMO-01`, `totalAmount: 1000000`.
3. **Demo Chống Trùng Lặp 2 lớp (Idempotency) với `sendCount = 3`:**
   - Gọi `POST /api/v1/simulator/sign-and-send`:
     ```json
     {
       "provider": "SEPAY",
       "eventId": "evt-demo-dup-01",
       "invoiceCode": "INV-DEMO-01",
       "amount": 1200000,
       "transactionRef": "FT-DEMO-01",
       "invalidSignature": false,
       "expiredTimestamp": false,
       "sendCount": 3
     }
     ```
   - **Kết quả kỳ vọng:**
     - `attempt 1`: `202 ACCEPTED` (`duplicate: false`)
     - `attempt 2` & `attempt 3`: `202 DUPLICATE_IGNORED` (`duplicate: true`)
   - Gọi `GET /api/v1/invoices` → kiểm tra `INV-DEMO-01` chỉ bị gạch nợ **đúng 1 lần** (`paidAmount = 1200000`, `overpaidAmount = 200000`, `status = PAID`).
   - *(Điểm cộng nếu mở terminal kiểm tra Redis)*:
     ```powershell
     docker exec -it webhook-engine-redis redis-cli TTL "webhook:idemp:SEPAY:evt-demo-dup-01"
     ```
     Show số giây TTL nằm trong khoảng `86400..90000` (24h + Random Jitter chống Cache Avalanche).
4. **Demo Bảo mật HMAC & Anti-Replay:**
   - Gọi lại `/simulator/sign-and-send` với `invalidSignature: true` → **`401`** (`"Invalid webhook signature"`).
   - Gọi lại với `expiredTimestamp: true` (lùi > 300s) → **`401`** (`"Webhook timestamp expired or outside tolerance window"`).
   - Nhấn mạnh: *Request sai chữ ký/quá hạn bị chặn trước khi chạm Redis và MySQL nên DB không hề bị rác.*
5. **Demo Dead-Letter Queue (DLQ), Dynamic Search & Manual Replay:**
   - Gọi `/simulator/sign-and-send` bắn vào hóa đơn **chưa tồn tại** (`invoiceCode: "INV-MISSING-99"`, `eventId: "evt-demo-dlq-01"`, `sendCount: 1`) → Ingestion vẫn trả `202 ACCEPTED`, nhưng Worker nhận diện `NonRetryableWebhookException` nên đẩy thẳng vào **`DEAD_LETTER`** (không retry 5 lần vô ích).
   - Gọi Dynamic Search: `GET /api/v1/admin/webhooks?status=DEAD_LETTER&provider=SEPAY` → thấy rõ bản ghi `evt-demo-dlq-01` kèm `errorMessage: "Invoice not found with code: INV-MISSING-99"`. *(Ghi lại `id` của webhook event)*.
   - Tạo bù hóa đơn `INV-MISSING-99` (`POST /api/v1/invoices`), rồi gọi `POST /api/v1/admin/webhooks/{id}/replay` → trả `202` reset về `PENDING`, JobRunr chạy lại và gạch nợ thành **`PROCESSED`**.
   - Gọi `GET /api/v1/admin/summary` để xem toàn bộ KPI hệ thống đã cập nhật khớp 100%.

---

### Bước 4 — Demo Bảo mật JWT: Rotation, Reuse Detection & Instant Logout (2–3 phút)
1. **Refresh Token Rotation:**
   - Gọi `POST /api/v1/auth/refresh` với `refreshToken_1` (lấy lúc login admin) → nhận `accessToken_2` + `refreshToken_2`.
2. **Phát hiện tái sử dụng (Reuse Detection):**
   - Giả lập hacker dùng lại `refreshToken_1` (đã bị thu hồi sau rotation) gọi `POST /api/v1/auth/refresh` → nhận **`401`** (`"Refresh token reuse detected. Session family revoked."`).
   - Thử dùng `refreshToken_2` hợp lệ trước đó gọi `/refresh` → **cũng nhận `401`** vì cả `family_id` đã bị thu hồi!
3. **Instant Revocation khi Logout (Redis JTI Blacklist):**
   - Login lại lấy `accessToken_3`, dán vào **Authorize**, gọi `GET /api/v1/auth/me` → `200 OK`.
   - Gọi `POST /api/v1/auth/logout` (kèm `refreshToken_3`).
   - Dùng lại chính `accessToken_3` đó gọi `GET /api/v1/auth/me` → lập tức bị chặn **`401`** dù token vẫn còn hạn 15 phút, vì `jti` đã nằm trong Redis key `auth:blacklist:{jti}`.

---

### Bước 5 — Kết thúc Demo (Load Test k6 / Test Coverage) (1–2 phút)
- Mở `k6/webhook-load-test.js` hoặc chạy thử:
  ```powershell
  k6 run k6/webhook-load-test.js
  ```
  *(Hoặc trình bày kịch bản `100 VUs` trong 30 giây, pha trộn 30% request trùng để đo `p(95) < 30ms`, `http_req_failed < 1%`)*.
- Chốt bằng bộ test tự động (`mvn test` pass **70/70** unit & integration tests).

---

## PHẦN 3: BỘ CÂU HỎI CHECK CODE & VẤN ĐÁP KỸ THUẬT (BACKEND DEEP-DIVE)

### Nhóm A: Bảo mật Webhook & Ingestion

#### Câu 1: Mở `WebhookController.java`, tại sao tham số body lại nhận `@RequestBody String rawBody` rồi vào Service mới `objectMapper.readTree(rawBody)`, sao không nhận luôn `@RequestBody WebhookPayloadRequest` cho tiện?
- **File chỉ chứng:** [`WebhookController.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/controller/WebhookController.java#L44-L45), [`WebhookIngestionServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookIngestionServiceImpl.java#L63-L64)
- **Trả lời:**
  - Chữ ký `X-Signature` được đối tác tính theo công thức `HMAC_SHA256("{X-Timestamp}.{rawBody}", secretKey)` trên **chuỗi JSON thô từng byte** họ gửi đi.
  - Nếu để Spring Boot parse sang Java DTO rồi serialize ngược lại thành String để verify HMAC, chỉ cần khác dấu cách, thứ tự field, hay `1000.0` vs `1000.00` là chữ ký sẽ **sai 100%**.
  - Vì vậy Controller bắt buộc giữ nguyên `rawBody` dạng `String` để `WebhookSecurityServiceImpl` verify chữ ký trước, hợp lệ rồi mới parse `JsonNode`.

#### Câu 2: Trong `HmacSignatureUtil.java`, tại sao không dùng `expectedHex.equals(provided)` mà phải dùng `MessageDigest.isEqual(...)`?
- **File chỉ chứng:** [`HmacSignatureUtil.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/util/HmacSignatureUtil.java#L46-L57)
- **Trả lời:**
  - `String.equals()` so sánh từng ký tự từ trái sang phải và **dừng ngay (short-circuit)** tại ký tự đầu tiên khác nhau → kẻ tấn công đo thời gian phản hồi nano-giây có thể dò từng ký tự hex (**Timing Attack**).
  - `MessageDigest.isEqual()` so sánh **thời gian hằng số (constant-time)** trên toàn bộ mảng byte bất kể sai ở ký tự đầu hay ký tự cuối.

#### Câu 3: Tại sao phải check Timestamp (`±300s`) và HMAC trước khi ghi Redis/MySQL? Kẻ xấu gửi lại gói tin hợp lệ trong vòng 300s thì sao?
- **File chỉ chứng:** [`WebhookSecurityServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookSecurityServiceImpl.java#L31-L78), [`WebhookIngestionServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookIngestionServiceImpl.java#L52-L77)
- **Trả lời:**
  - Kiểm tra bảo mật trước giúp chặn request giả mạo ở lớp ngoài, không để attacker spam rác key Redis hay rác bảng `webhook_events`.
  - Nếu gói tin bị chụp lén và gửi lại **sau 300s**: `WebhookSecurityServiceImpl` chặn `401` (Anti-Replay).
  - Nếu bị gửi lại **trong vòng 300s** với đúng `X-Event-Id` cũ: đã có Lớp 1 Redis + Lớp 2 MySQL `UNIQUE(provider, event_id)` chặn trùng, trả `202 DUPLICATE_IGNORED` và không cộng tiền lần 2.

---

### Nhóm B: Redis, Idempotency 3 Tầng & Cache Avalanche

#### Câu 4: Giải thích cơ chế chống trùng lặp khi 100 request giống nhau bắn vào cùng 1 mili-giây? Nếu chỉ kiểm tra `redis.hasKey()` rồi mới `redis.set()` có lỗi gì không?
- **File chỉ chứng:** [`WebhookIdempotencyServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookIdempotencyServiceImpl.java#L31-L43), [`WebhookIngestionServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookIngestionServiceImpl.java#L66-L105)
- **Trả lời:**
  - Nếu check `hasKey()` rồi mới `set()` sẽ dính race condition *Check-Then-Act* (cả 100 luồng cùng thấy `hasKey == false`). Code dùng `opsForValue().setIfAbsent(...)` — tương ứng lệnh **atomic `SET ... NX EX`** trên Redis đơn luồng nên chỉ đúng 1 request nhận `true`.
  - Kể cả trong trường hợp hiếm gặp (Redis tạm mất kết nối, key hết TTL, hoặc race), **Lớp 2 MySQL** dùng `saveAndFlush()` với ràng buộc `UNIQUE(provider, event_id)` trên `webhook_events` sẽ ném `DataIntegrityViolationException` → bắt lại và vẫn trả `202 DUPLICATE_IGNORED` để đối tác ngừng retry.
  - Ở **Lớp 3 Worker**, bảng `payment_transactions` có `UNIQUE(webhook_event_id)` + check `existsByWebhookEventId(...)`.

#### Câu 5: Nếu Redis sập giữa chừng thì hệ thống có chết không? Và nếu Redis `SETNX` thành công xong MySQL bị lỗi kết nối thì sao?
- **File chỉ chứng:** [`WebhookIdempotencyServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookIdempotencyServiceImpl.java#L38-L57), [`WebhookIngestionServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookIngestionServiceImpl.java#L104-L115)
- **Trả lời:**
  - Nếu Redis lỗi (`DataAccessException`), `acquireLock` log warning và trả `true` (**fail-open**), nhường Lớp 2 MySQL gánh trách nhiệm chống trùng → không làm mất webhook nhận tiền.
  - Nếu `SETNX` Redis đã giữ khóa nhưng lưu MySQL thất bại vì lỗi kỹ thuật (khác lỗi trùng), khối `catch (RuntimeException ex)` lập tức gọi `webhookIdempotencyService.releaseLock(...)` để xóa khóa Redis, giúp lần retry tiếp theo của đối tác không bị chặn oan.

#### Câu 6: Tại sao trong `WebhookIdempotencyServiceImpl` lại cộng thêm `ThreadLocalRandom` (Jitter) vào TTL 24h? Tại sao chỉ cộng (`+`) không trừ (`-`), và sao không làm cho Redis JWT blacklist?
- **File chỉ chứng:** [`WebhookIdempotencyServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookIdempotencyServiceImpl.java#L65-L73), [`TokenRevocationServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/TokenRevocationServiceImpl.java#L27-L38)
- **Trả lời:**
  - Cộng jitter ngẫu nhiên (`0..3600s` vào TTL 24h) để tránh **Cache Avalanche (tuyết lở)**: nếu có 10.000 webhook đổ về lúc flash sale, chúng sẽ hết hạn rải rác từ `24h` đến `25h` thay vì chết đồng loạt cùng 1 giây và dội xuống MySQL.
  - Chỉ **cộng thêm (`+`)**, không trừ bớt (`-`), để bảo đảm khóa luôn sống tối thiểu đủ 24 giờ như SLA thiết kế.
  - Không áp dụng jitter cho `auth:blacklist:{jti}` vì TTL của blacklist phải bằng chính xác `expiresAt - now`: ngắn hơn sẽ gây lỗ hổng bảo mật (token đã logout vẫn dùng được), dài hơn thì vô ích vì JWT hết hạn đã bị chặn ngay bước verify chữ ký.

---

### Nhóm C: JobRunr Worker, Transaction, Retry & Optimistic Locking

#### Câu 7: Mở `WebhookProcessingServiceImpl.java`, tại sao anh không đặt `@Transactional` thẳng lên hàm `processWebhookEvent` mà phải chia 3 pha `TransactionTemplate`?
- **File chỉ chứng:** [`WebhookProcessingServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookProcessingServiceImpl.java#L49-L87)
- **Trả lời (Rất hay bị hỏi khi check code!):**
  - Nếu bọc toàn bộ hàm trong một `@Transactional` duy nhất:
    1. Khi gạch nợ gặp lỗi nghiệp vụ (`NonRetryableWebhookException`) hoặc lỗi tạm thời (`OptimisticLockingFailureException`), nếu ta ném exception ra cho JobRunr biết để retry thì **toàn bộ transaction sẽ rollback** → mọi cập nhật `status = DEAD_LETTER` hay `retryCount++` đều bị hủy mất!
    2. Ngược lại, nếu nuốt exception để giữ lại trạng thái `DEAD_LETTER`/`retryCount` trong cùng transaction thì JobRunr tưởng job thành công nên sẽ **không retry**.
  - Tách 3 pha độc lập giải quyết triệt để:
    - **TX1:** Đánh dấu `PROCESSING`.
    - **TX2 (`settleEventTransactionally`):** Gạch nợ + ghi `PaymentTransaction` + `PROCESSED`. Nếu fail, TX2 rollback sạch sẽ không mất cân đối tiền.
    - **TX3:**
      - Bắt `NonRetryableWebhookException` → ghi `DEAD_LETTER` rồi **return bình thường** (JobRunr dừng retry).
      - Bắt `RuntimeException` tạm thời → ghi nhận `retryCount++` rồi **ném lại `ex`** để JobRunr retry theo Exponential Backoff (tối đa **5 lần**; quá 5 lần đánh `DEAD_LETTER`).

#### Câu 8: Làm thế nào xử lý thanh toán đồng thời (2 webhook khác `eventId` cùng trả tiền vào 1 hóa đơn lúc 1ms) để không bị sai số dư (`Lost Update`)?
- **File chỉ chứng:** [`Invoice.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/entity/Invoice.java#L62-L64), [`WebhookProcessingServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookProcessingServiceImpl.java#L121-L139)
- **Trả lời:**
  - Dùng `BigDecimal` (`scale = 2, HALF_UP`) để tránh sai số dấu phẩy động.
  - Entity `Invoice` gắn `@Version` (**JPA Optimistic Locking**). Trong TX2, gọi `invoiceRepository.saveAndFlush(invoice)` để Hibernate thực thi ngay câu SQL `UPDATE invoices SET ..., version = version + 1 WHERE id = ? AND version = ?`.
  - Nếu 2 worker đọc cùng `version = 0` và ghi đồng thời, worker thứ 2 cập nhật được `0 rows` → Spring ném `OptimisticLockingFailureException` → TX2 rollback sạch, TX3 ghi `retryCount++` và rethrow cho JobRunr tự chạy lại trên dữ liệu `version = 1` mới nhất.

#### Câu 9: Tại sao đã có bảng `webhook_events` rồi còn sinh thêm bảng `payment_transactions`?
- **File chỉ chứng:** [`WebhookEvent.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/entity/WebhookEvent.java), [`PaymentTransaction.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/entity/PaymentTransaction.java)
- **Trả lời:**
  - `webhook_events` là **Inbox / Audit Log kỹ thuật**: lưu toàn bộ webhook hợp lệ gửi tới (kể cả event sai `invoiceCode` rơi vào `DEAD_LETTER`, hoặc webhook của hóa đơn `CANCELLED`).
  - `payment_transactions` là **Sổ cái tài chính (Ledger)**: chỉ ghi nhận những giao dịch **đã gạch nợ thành công** vào một `Invoice`, hỗ trợ xem lịch sử thanh toán nhiều đợt (`PARTIAL` → `PAID`) và khóa `UNIQUE(webhook_event_id)` làm chốt chặn idempotency cuối cùng.

---

### Nhóm D: JWT Rotation, Reuse Detection, RBAC & EasyBooks Checkout

#### Câu 10: JWT là stateless, vậy khi user bấm Logout làm sao vô hiệu hóa Access Token ngay lập tức nếu token vẫn còn hạn 15 phút?
- **File chỉ chứng:** [`JwtServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/JwtServiceImpl.java#L37-L49), [`TokenRevocationServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/TokenRevocationServiceImpl.java#L27-L56), [`JwtAuthenticationFilter.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/security/JwtAuthenticationFilter.java#L49-L63)
- **Trả lời:**
  - Mỗi Access Token sinh ra đều gắn một `jti` (UUID ngẫu nhiên).
  - Khi gọi `/logout` hoặc `/revoke-all`, `AuthServiceImpl` lưu key `auth:blacklist:{jti}` vào Redis với **TTL = thời gian sống còn lại của token (`exp - now`)**.
  - `JwtAuthenticationFilter` sau khi verify chữ ký và hạn dùng của JWT sẽ kiểm tra `!tokenRevocationService.isBlacklisted(claims.jti())` → nếu có trong blacklist sẽ không set `SecurityContext` và trả `401`. Khi JWT tự hết hạn thì key Redis cũng tự hết TTL, không tốn RAM lưu dài hạn.

#### Câu 11: Mở `AuthServiceImpl.java` hàm `refresh(...)`: tại sao chỗ phát hiện Reuse Detection lại phải bọc `revokeAllByFamilyId` trong `transactionTemplate.executeWithoutResult(...)` rồi mới `throw BusinessException`?
- **File chỉ chứng:** [`AuthServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/AuthServiceImpl.java#L77-L118)
- **Trả lời (Câu hỏi check code rất hay):**
  - `BusinessException` kế thừa `RuntimeException`. Nếu ta gắn `@Transactional` lên toàn bộ method `refresh(...)`, khi ném `BusinessException(401)` ra ngoài, Spring sẽ **mặc định rollback toàn bộ transaction** — tức là lệnh `UPDATE refresh_tokens SET revoked = true WHERE family_id = ...` sẽ bị rollback theo, làm kẻ tấn công vẫn giữ được family token!
  - Do đó `refresh(...)` không gắn `@Transactional` ở ngoài, mà dùng `transactionTemplate.executeWithoutResult(...)` để **commit chắc chắn lệnh thu hồi cả `family_id` vào MySQL trước**, sau đó mới ném `401 Unauthorized`.

#### Câu 12: Tại sao Refresh Token trong DB lại hash bằng SHA-256 (`TokenHashUtil`) mà không hash bằng BCrypt như mật khẩu?
- **File chỉ chứng:** [`AuthServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/AuthServiceImpl.java#L80-L82), [`RefreshTokenRepository.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/repository/RefreshTokenRepository.java#L12-L13)
- **Trả lời:**
  - Mật khẩu do người dùng đặt nên ngắn/dễ đoán → cần BCrypt (chậm + salt ngẫu nhiên) để chống brute-force.
  - Refresh Token là chuỗi ngẫu nhiên dài sinh từ `SecureRandom` có entropy rất cao, không thể brute-force bằng từ điển; đồng thời khi user gửi `refreshToken` lên `/auth/refresh` (không cần gửi kèm `id` của token), Backend cần tra cứu trực tiếp trong DB bằng `findByTokenHash(sha256Hex)`. BCrypt dùng salt ngẫu nhiên mỗi lần hash nên không thể lookup trực tiếp qua index `WHERE token_hash = ?` như SHA-256.

#### Câu 13: Phân quyền RBAC và chống truy cập chéo dữ liệu (IDOR) đang được kiểm tra ở đâu?
- **File chỉ chứng:** [`SecurityConfig.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/config/SecurityConfig.java#L31-L55), [`CheckoutController.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/controller/CheckoutController.java#L27), [`InvoiceController.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/controller/InvoiceController.java#L41), [`InvoiceServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/InvoiceServiceImpl.java#L140-L148)
- **Trả lời:**
  - **Lớp 1 — Route RBAC:** `SecurityConfig` khóa `/api/v1/admin/**`, `/api/v1/simulator/**`, `POST /api/v1/invoices` chỉ cho `hasRole("ADMIN")`.
  - **Lớp 2 — Method Security:** `@EnableMethodSecurity` + `@PreAuthorize("hasRole('ADMIN')")` / `@PreAuthorize("hasAnyRole('USER', 'ADMIN')")` gắn trực tiếp trên các Controller.
  - **Lớp 3 — Anti-IDOR tại Service:** `GET /api/v1/invoices` lọc theo `user_id` nếu là `ROLE_USER`; còn các thao tác theo `id` (`transactions`, `cancel`, `checkout/pay`) đều qua `assertOwnerOrAdmin(...)`, trả `403 Forbidden` nếu `ROLE_USER` đụng vào hóa đơn không phải của mình.

#### Câu 14: Mở `CheckoutServiceImpl.java` hàm `payOrder(...)`: tại sao lại dùng `invoiceRepository.findByIdWithUser(invoiceId)` mà không dùng `findById` hoặc gắn `@Transactional`?
- **File chỉ chứng:** [`CheckoutServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/CheckoutServiceImpl.java#L99-L103), [`InvoiceRepository.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/repository/InvoiceRepository.java#L18-L19)
- **Trả lời:**
  - `Invoice.user` là `@ManyToOne(fetch = FetchType.LAZY)` và dự án tắt `spring.jpa.open-in-view: false`. Nếu gọi `findById` không có transaction, truy cập `invoice.getUser().getUsername()` trong `assertOwnerOrAdmin` sẽ ném `LazyInitializationException`.
  - Ta cũng không muốn bọc cả hàm `payOrder` trong `@Transactional` vì không nên giữ DB transaction/connection mở trong lúc chạy `webhookIngestionService.ingest(...)` (vốn tự quản lý transaction ngắn qua `TransactionTemplate` và enqueue JobRunr). Do đó dùng `LEFT JOIN FETCH i.user` trong `findByIdWithUser` là gọn và tối ưu nhất.

#### Câu 15: Trong `EasyBooks Checkout`, tại sao `payOrder` lại gọi `webhookIngestionService.ingest(...)` mà không cộng tiền thẳng vào `Invoice`? Và tại sao không tách thêm một service ngoài?
- **File chỉ chứng:** [`CheckoutServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/CheckoutServiceImpl.java#L140-L152)
- **Trả lời:**
  - Nếu cộng tiền trực tiếp trong `payOrder`, toàn bộ kiến trúc Webhook Engine (HMAC verify, Redis Lock, `webhook_events` audit log, JobRunr retry, `payment_transactions` 1-1) bị bỏ qua. Gọi qua `webhookIngestionService.ingest(...)` với chữ ký HMAC thật chứng minh luồng bất đồng bộ chạy đầu-cuối thật sự.
  - Gọi trong cùng Backend (như `SimulatorServiceImpl`) giúp demo gọn trong 1 service, không phụ thuộc thêm container Docker hay port loopback khi chạy integration test (`MockMvc`). Nếu lên môi trường microservice thật, chỉ cần thay đoạn gọi `ingest(...)` thành HTTP client gọi sang Gateway service độc lập.

---

### Nhóm E: Dynamic Search, Exception Handling & Cải Tiến Concurrency (Race Conditions)

#### Câu 16: Mở `WebhookEventRepositoryCustomImpl.java`, tại sao lại tự nối JPQL bằng `EntityManager` thay vì dùng `@Query` với `(:status IS NULL OR w.status = :status)`?
- **File chỉ chứng:** [`WebhookEventRepositoryCustomImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/repository/impl/WebhookEventRepositoryCustomImpl.java#L37-L90)
- **Trả lời:**
  - Kiểu `(:param IS NULL OR w.col = :param)` dễ khiến MySQL optimizer bỏ qua index (`idx_webhook_status_created`) và quét toàn bảng khi dữ liệu lớn.
  - Nối mệnh đề `WHERE` động chỉ cho những field khác `null`, kết hợp bind tham số `TypedQuery.setParameter` (chống SQL Injection), whitelist `ALLOWED_SORT_FIELDS` cho `ORDER BY` và tách riêng `countQuery` / `dataQuery` (khi `total == 0` return rỗng ngay, đỡ tốn 1 query data).

#### Câu 17: Nếu người hỏi check code `WebhookIngestionServiceImpl.java` dòng 119–127 hoặc `WebhookAdminServiceImpl.replayWebhook` và hỏi: *"Chỗ này có tiềm ẩn Race Condition nào không?"* thì trả lời sao?
- **File chỉ chứng:** [`WebhookIngestionServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookIngestionServiceImpl.java#L119-L127), [`WebhookAdminServiceImpl.java`](file:///d:/softdreams/pre_project/project_1/backend/src/main/java/com/Minh/backend/service/impl/WebhookAdminServiceImpl.java#L66-L91), [`RACE_CONDITION_ANALYSIS.md`](file:///d:/softdreams/pre_project/project_1/docs/RACE_CONDITION_ANALYSIS.md)
- **Trả lời (Chủ động nhận diện — điểm cộng cực lớn):**
  - Có 4 điểm có thể tối ưu thêm khi scale cao đã được phân tích sẵn trong `RACE_CONDITION_ANALYSIS.md`:
    1. **Cập nhật `jobId` vs Worker (`WebhookIngestionServiceImpl`):** Sau `enqueue`, hàm mở TX mới đọc lại cả entity và `save(event)` (Hibernate `UPDATE` toàn bộ cột). Nếu JobRunr Worker chạy xong trước lúc TX này ghi, `status = PROCESSED` có thể bị ghi đè ngược về `PENDING`. **Cách sửa:** Dùng `@Modifying @Query("UPDATE WebhookEvent w SET w.jobId = :jobId WHERE w.id = :id")` chỉ update đúng cột `job_id`, hoặc truyền `UUID` tạo sẵn cho `jobScheduler.enqueue(uuid, ...)`.
    2. **Replay đồng thời (`WebhookAdminServiceImpl.replayWebhook`):** Hai Admin bấm Replay cùng lúc đều qua được check `DEAD_LETTER` trên RAM, và `enqueue` nằm trước lúc `@Transactional` commit. **Cách sửa:** Conditional update nguyên tử (`WHERE id = :id AND status = 'DEAD_LETTER'`) và enqueue qua `TransactionSynchronizationManager` `afterCommit()`.
    3. **Outbox Gap:** Nếu DB commit `PENDING` nhưng `jobScheduler.enqueue` lỗi mạng/DB ngay lúc đó, event nằm chờ ở `PENDING`. **Cách sửa:** Thêm `@Scheduled` sweeper job quét các `PENDING` quá N phút để enqueue lại.
    4. **Duplicate `invoiceCode` race:** Bắt `DataIntegrityViolationException` trong `InvoiceServiceImpl.createInvoice` để trả `400` thay vì `500` nếu 2 request tạo cùng mã hóa đơn cùng 1 ms.
