# IMPLEMENTATION ROADMAP & CHECKLIST
**Project:** Idempotent Payment & Invoice Webhook Engine  
**Tech Stack:** Java 21, Spring Boot 3.x, PostgreSQL 16, Redis 7, JobRunr, Flyway, JUnit 5, Testcontainers, k6  
**Mục tiêu:** Xây dựng hệ thống nhận Webhook thanh toán/hóa đơn an toàn (HMAC-SHA256), chống trùng lặp tuyệt đối (2-Layer Idempotency), xử lý bất đồng bộ (Outbox + JobRunr) và chịu tải cao.

---

## PHA 1: Khởi tạo Hạ tầng & Database Schema (Ngày 1 - Sáng)
*Mục tiêu: Chạy 1 lệnh Docker là lên đủ DB, Redis, App và tự động tạo bảng chuẩn xác.*

- [ ] **1.1. Khởi tạo Project Spring Boot 3 (Java 21)**
  - Dependencies: `Spring Web`, `Spring Data JPA`, `Validation`, `PostgreSQL Driver`, `Flyway Migration`, `Spring Data Redis`, `JobRunr Spring Boot Starter`, `Lombok`, `SpringDoc OpenAPI (Swagger)`.
- [ ] **1.2. Dựng `docker-compose.yml` cho môi trường Local**
  - Container `postgres:16-alpine` (port 5432, DB `webhook_engine`).
  - Container `redis:7-alpine` (port 6379).
  - *Tiêu chí xong:* `docker compose up -d` chạy xanh cả 2 service.
- [ ] **1.3. Viết Flyway Migration (`V1__init_schema.sql`)**
  - Bảng `webhook_events`: lưu raw payload (`JSONB`), `provider`, `event_id`, `signature`, `status`, `retry_count`, `error_message`. **Bắt buộc có `CONSTRAINT uk_provider_event UNIQUE (provider, event_id)`**.
  - Bảng `invoices`: lưu `invoice_code`, `total_amount` (`NUMERIC(18,2)`), `paid_amount`, `overpaid_amount`, `status`, **`version` (`BIGINT` cho `@Version`)**.
  - Bảng `payment_transactions`: lưu `transaction_ref` (`UNIQUE`), `invoice_id`, `webhook_event_id` (`UNIQUE`), `amount`, `paid_at`.
  - *Tiêu chí xong:* Start Spring Boot app, Flyway tự chạy tạo đủ 3 bảng + các bảng hệ thống của JobRunr (`jobrunr_*`).

---

## PHA 2: Lớp Bảo mật & Tiếp nhận Webhook Nhanh (Ngày 1 - Chiều)
*Mục tiêu: Chặn đứng request giả mạo/hết hạn từ vòng ngoài, lưu DB & đẩy queue trong < 15ms.*

- [ ] **2.1. Cấu hình Secret Key theo từng đối tác (`application.yml`)**
  - Map `webhook.providers.sepay.secret-key`, `webhook.providers.payos.secret-key`.
- [ ] **2.2. Implement `HmacSignatureVerifier`**
  - Công thức ký: `HMAC-SHA256(timestamp + "." + rawRequestBody, secretKey)` -> Hex/Base64.
  - **Kỹ thuật bắt buộc:** Dùng `MessageDigest.isEqual()` để so sánh chữ ký (chống *Timing Attack*).
  - Kiểm tra `Math.abs(now - timestamp) <= 300` giây (chống *Replay Attack*).
- [ ] **2.3. Implement `WebhookIngestionController` (`POST /api/v1/webhooks/{provider}`)**
  - Đọc raw body dạng `String` (không parse DTO trước khi verify chữ ký để tránh lệch thứ tự field JSON).
  - Verify Timestamp & Signature -> Sai trả `401 Unauthorized`.
  - Gọi `WebhookIngestionService` -> Thành công (kể cả trùng) trả `202 Accepted`.
- [ ] **2.4. Viết API tiện ích cho Demo (`SimulatorController`)**
  - `POST /api/v1/invoices`: Tạo nhanh hóa đơn mẫu (`INV-2026-001`, 1.000.000đ).
  - `POST /api/v1/simulator/sign-and-send`: Tự động ký HMAC hợp lệ và bắn sang endpoint webhook chính để dễ test trên Swagger.

---

## PHA 3: Chống Trùng Lặp 2 Lớp & Async Worker (Ngày 2)
*Mục tiêu: Đảm bảo 100 request trùng bắn cùng lúc chỉ gạch nợ đúng 1 lần; lỗi tạm thời tự động retry.*

- [ ] **3.1. Implement 2-Layer Idempotency (`WebhookIngestionService`)**
  - **Lớp 1 (Redis):** Gọi `redisTemplate.opsForValue().setIfAbsent("idemp:" + provider + ":" + eventId, "1", Duration.ofHours(24))`. Nếu `false` -> trả về `DUPLICATE_IGNORED` ngay lập tức.
  - **Lớp 2 (PostgreSQL):** Lưu `WebhookEvent` (`status = PENDING`). Bắt `DataIntegrityViolationException` (phòng trường hợp Redis mất key hoặc race condition) -> trả `DUPLICATE_IGNORED`.
  - Enqueue job vào JobRunr: `jobScheduler.enqueue(() -> processorWorker.processEvent(savedEvent.getId()))`.
- [ ] **3.2. Implement Domain Logic & State Machine trên Entity `Invoice`**
  - Dùng `BigDecimal` cho mọi phép cộng/trừ/so sánh.
  - Chặn gạch nợ nếu hóa đơn đã `CANCELLED` hoặc `PAID` (ném `NonRetryableBusinessException`).
  - Xử lý đủ 3 trường hợp:
    - `paidAmount < totalAmount` -> `PARTIAL`
    - `paidAmount == totalAmount` -> `PAID`
    - `paidAmount > totalAmount` -> `PAID` + ghi nhận phần dư vào `overpaid_amount`.
- [ ] **3.3. Implement `WebhookProcessorWorker` với JobRunr**
  - Gắn `@Job(name = "Process Webhook #%0", retries = 5)` và `@Transactional`.
  - Guard clause đầu hàm: nếu `event.getStatus() == COMPLETED` thì `return` ngay.
  - Phân loại Exception:
    - Gặp `OptimisticLockingFailureException` hoặc lỗi kết nối DB -> Cập nhật `retry_count`, giữ trạng thái `RETRY_SCHEDULED` và `throw ex` để JobRunr tự retry theo Exponential Backoff.
    - Gặp `NonRetryableBusinessException` (sai mã hóa đơn, hóa đơn đã hủy) -> Đánh dấu `DEAD_LETTER`, lưu `error_message` và **không throw** để dừng retry vô ích.
- [ ] **3.4. Viết API Admin vận hành (`AdminWebhookController`)**
  - `GET /api/v1/admin/webhooks?status=DEAD_LETTER`: Xem danh sách các event lỗi nghiệp vụ cần đối soát tay.
  - `POST /api/v1/admin/webhooks/{id}/replay`: Cho phép Admin kích hoạt chạy lại event sau khi đã sửa dữ liệu hóa đơn.

---

## PHA 4: Kiểm Thử Toàn Diện 10 Kịch Bản Lỗi & Benchmark (Ngày 3 - Sáng)
*Mục tiêu: Có bằng chứng định lượng (Integration Test xanh + báo cáo k6) để trình bày với Mentor.*

- [ ] **4.1. Viết Integration Test (`WebhookResilienceIT.java` với JUnit 5)**
  - [ ] Case 1: Sai chữ ký HMAC -> Trả `401`, DB không có bản ghi.
  - [ ] Case 2: Timestamp quá 5 phút -> Trả `401`.
  - [ ] Case 3: Bắn trùng tuần tự 3 lần cùng `event_id` -> Chỉ có 1 `payment_transaction`.
  - [ ] Case 4: **Concurrency Test (`CountDownLatch` 20 threads)** bắn cùng 1 `event_id` trong 1ms -> Đúng 1 giao dịch thành công, 19 request bị chặn êm đẹp.
  - [ ] Case 5: **Optimistic Lock Test** bắn cùng lúc 2 event hợp lệ (`400k` + `600k`) vào cùng 1 hóa đơn `1.000k` -> Tổng `paid_amount` đạt đủ `1.000k`, không bị Lost Update.
  - [ ] Case 6: Thanh toán thiếu (`600k / 1.000k`) -> Status `PARTIAL`.
  - [ ] Case 7: Thanh toán thừa (`1.200k / 1.000k`) -> Status `PAID`, `overpaid_amount = 200k`.
  - [ ] Case 8: Hóa đơn không tồn tại / đã hủy -> Chuyển thẳng sang `DEAD_LETTER`, không retry.
  - [ ] Case 9: Xóa sạch Redis (`FLUSHALL`) rồi bắn lại `event_id` cũ -> Lớp DB `UNIQUE` vẫn chặn được.
  - [ ] Case 10: Giả lập Worker lỗi tạm thời 2 lần đầu -> Lần 3 tự phục hồi thành công.
- [ ] **4.2. Chạy k6 Load Test (`k6/webhook-load-test.js`)**
  - Bắn 100 VUs trong 30 giây (trộn lẫn 70% event mới, 30% event trùng lặp).
  - Đo lường: RPS, p95 latency của API Ingestion (< 30ms), và kiểm tra tổng tiền trong `invoices` khớp 100% với tổng `payment_transactions`.

---

## PHA 5: Đóng Gói & Chuẩn Bị Demo với Mentor (Ngày 3 - Chiều)
*Mục tiêu: Tech Lead clone repo về đọc README là hiểu ngay kiến trúc và tư duy kỹ thuật.*

- [ ] **5.1. Hoàn thiện `README.md`**
  - Sơ đồ kiến trúc tổng quan & Sequence Diagram (dùng Mermaid) cho luồng Ingestion + Idempotency + JobRunr Worker.
  - Bảng giải thích các kỹ thuật chống lỗi đã áp dụng (HMAC, 2-Layer Idempotency, Optimistic Lock, Transactional Inbox, DLQ).
  - Hướng dẫn chạy nhanh trong 3 bước (`docker compose up` -> `mvn test` -> mở Swagger UI & JobRunr Dashboard).
- [ ] **5.2. Kiểm tra lần cuối trước khi báo cáo**
  - Đảm bảo không hardcode secret/password trong code.
  - Đảm bảo `mvn clean test` chạy một lèo xanh hết toàn bộ test case.
  - Mở sẵn 3 tab trình duyệt khi demo: **Swagger UI** (`:8080/swagger-ui.html`), **JobRunr Dashboard** (`:8000`), và **DBeaver** kết nối vào PostgreSQL.