# Báo Cáo Tổng Kết Dự Án — Pha 1 & Pha 2

> **Dự án:** Idempotent Payment & Invoice Webhook Engine  
> **Ngày lập báo cáo:** 2026-12-17  
> **Phạm vi:** Nền tảng kiến trúc Monorepo, Quy trình Spec-Driven + Regression Gate, và Tính năng `webhook-ingestion-and-invoice-settlement` (Pha 1 & Pha 2) + Swagger UI + Redis Docker.

---

## 1. Tổng quan Kiến trúc & Công nghệ

Hệ thống tiếp nhận thông báo biến động số dư (Webhook) từ các cổng thanh toán bên thứ 3 (`SEPAY`, `PAYOS`), xác thực tính toàn vẹn dữ liệu, đảm bảo tính lũy đẳng đa tầng (không cộng tiền trùng lặp), và xử lý gạch nợ hóa đơn bất đồng bộ.

| Thành phần | Công nghệ / Phiên bản | Vai trò |
| :--- | :--- | :--- |
| **Backend** | Java 21, Spring Boot 3.4.3, Spring Data JPA | Kiến trúc 3-Layer (`Controller` -> `Service` -> `ServiceImpl` -> `Repository`) |
| **Database & Migration** | MySQL 8.x (`webhook_engine`), Flyway (`V1__init_schema.sql`) | Lưu trữ hóa đơn, webhook inbox, và sổ cái giao dịch |
| **Cache / Idempotency** | Redis 7 (`redis:7-alpine` trên Docker, cổng `6379`) | Chốt chặn chống trùng lặp tốc độ O(1) (`SETNX`, TTL 24h) |
| **Background Job** | JobRunr 7.3.2 (Dashboard cổng `8000`) | Xử lý gạch nợ bất đồng bộ & Retry Exponential Backoff (`retries = 5`) |
| **API Docs** | Springdoc OpenAPI 2.8.5 (`/swagger-ui.html`, `/v3/api-docs`) | Tài liệu OpenAPI 3 & giao diện test trực tiếp |
| **Frontend** | React 18, TypeScript (Strict), Vite 6, Axios, Vitest | Dashboard vận hành (Tạo hóa đơn, Simulator, Theo dõi, Audit & Replay) |

---

## 2. Các bài toán kỹ thuật đã giải quyết (Pha 1 & Pha 2)

### 2.1. Xác thực Webhook & Chống Replay Attack
- **Vấn đề:** Endpoint `POST /api/v1/webhooks/{provider}` mở public cho đối tác thanh toán gọi vào nên dễ bị giả mạo payload hoặc gửi lại (replay) gói tin cũ.
- **Giải pháp ([`WebhookSecurityServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/WebhookSecurityServiceImpl.java), [`HmacSignatureUtil.java`](../backend/src/main/java/com/Minh/backend/util/HmacSignatureUtil.java)):**
  - Bắt buộc 3 headers: `X-Event-Id`, `X-Timestamp` (Unix epoch seconds), và `X-Signature`.
  - Chặn Replay Attack: từ chối nếu `|now - X-Timestamp| > 300` giây (`401 Unauthorized`).
  - Xác thực toàn vẹn: tính `HMAC-SHA256("{X-Timestamp}.{rawBody}", secretKey)` với `secretKey` cấu hình theo từng provider trong [`application.yml`](../backend/src/main/resources/application.yml), so sánh constant-time bằng `MessageDigest.isEqual(...)` để chống timing attack.
  - Thứ tự thực thi: xác thực bảo mật **trước** khi chạm Redis/MySQL để request giả mạo không làm rác cache/DB.

### 2.2. Chống trùng lặp 3 lớp (Multi-Layer Idempotency)
- **Vấn đề:** Cổng thanh toán có thể retry nhiều lần hoặc gửi đồng thời cùng một sự kiện thanh toán; nếu xử lý lặp sẽ dẫn đến gạch nợ nhiều lần vào một hóa đơn.
- **Giải pháp ([`WebhookIdempotencyServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/WebhookIdempotencyServiceImpl.java), [`WebhookIngestionServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/WebhookIngestionServiceImpl.java)):**
  - **Lớp 1 — Redis Fast Gate (`SETNX`):** Chiếm khóa `webhook:idemp:{provider}:{eventId}` với TTL `24 giờ`. Nếu trùng, trả ngay `202 Accepted` (`DUPLICATE_IGNORED`, `duplicate = true`) mà không chạm MySQL. Có cơ chế fallback sang Lớp 2 nếu Redis tạm gián đoạn.
  - **Lớp 2 — MySQL Persistent Guard:** Ràng buộc `UNIQUE(provider, event_id)` trên bảng `webhook_events`; bắt `DataIntegrityViolationException` khi xảy ra race condition hoặc khi key Redis đã hết TTL. Cả event mới và trùng đều trả HTTP `202 Accepted` để đối tác ngừng retry.
  - **Lớp 3 — Worker Settlement Guard:** Ràng buộc `UNIQUE(webhook_event_id)` trên bảng `payment_transactions` kết hợp kiểm tra `existsByWebhookEventId(...)` trước khi cộng tiền, đảm bảo 1 webhook chỉ sinh tối đa 1 giao dịch tài chính.

### 2.3. Xử lý bất đồng bộ, Retry thông minh & Dead-Letter Replay (JobRunr)
- **Vấn đề:** Tác vụ gạch nợ DB có thể gặp lỗi tạm thời (xung đột ghi đồng thời) hoặc lỗi nghiệp vụ vĩnh viễn (hóa đơn không tồn tại / đã hủy). Nếu retry mù quáng sẽ gây nghẽn queue; nếu nuốt lỗi sẽ mất dữ liệu thanh toán.
- **Giải pháp ([`WebhookProcessingServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/WebhookProcessingServiceImpl.java), [`WebhookAdminServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/WebhookAdminServiceImpl.java)):**
  - Tách transaction làm 3 pha độc lập (`TX1`: chuyển `PROCESSING` -> `TX2`: gạch nợ nguyên tử -> `TX3`: xử lý trạng thái lỗi sau rollback).
  - **Lỗi nghiệp vụ không thể tự sửa (`NonRetryableWebhookException`):** thiếu hóa đơn, hóa đơn `CANCELLED`, sai JSON hoặc `amount <= 0` -> chuyển thẳng sang `DEAD_LETTER`, ghi `errorMessage`, không retry.
  - **Lỗi tạm thời (`OptimisticLockingFailureException` qua `@Version`, lỗi DB tạm thời):** tăng `retryCount` và ném exception ra cho JobRunr tự retry theo Exponential Backoff (tối đa `5` lần; vượt quá `5` lần chuyển `DEAD_LETTER`).
  - **Manual Replay (`POST /api/v1/admin/webhooks/{id}/replay`):** Cho phép admin đưa các event `DEAD_LETTER` quay lại `PENDING` (`retryCount = 0`) và enqueue lại vào JobRunr sau khi đã khắc phục nguyên nhân gốc.

### 2.4. Gạch nợ `BigDecimal` & Tách biệt Inbox kỹ thuật với Sổ cái tài chính
- **Giải pháp ([`V1__init_schema.sql`](../backend/src/main/resources/db/migration/V1__init_schema.sql)):**
  - Dùng `BigDecimal` (`DECIMAL(18, 2)`) xử lý chính xác 3 trạng thái thanh toán: một phần (`PARTIAL`), đủ (`PAID`), và trả thừa (`PAID` + ghi nhận `overpaid_amount`).
  - Bảng `invoices` dùng cột `version BIGINT` (`@Version`) để bảo vệ khi nhiều giao dịch cùng cập nhật một hóa đơn.
  - Tách rõ `webhook_events` (hộp thư đến kỹ thuật lưu raw JSON payload, trạng thái retry/lỗi) khỏi `payment_transactions` (sổ cái tài chính chuẩn hóa lưu `invoice_id`, `webhook_event_id`, `amount`, `balance_after`, `external_tx_ref`).

### 2.5. Dashboard Vận hành, Simulator, Swagger UI & Quy trình Kỷ luật
- **Frontend Dashboard ([`DashboardPage.tsx`](../frontend/src/pages/DashboardPage.tsx)):**
  - Khu vực 1: Tạo hóa đơn mẫu ([`InvoiceCreateForm.tsx`](../frontend/src/components/dashboard/InvoiceCreateForm.tsx)) & Giả lập ký HMAC / bắn webhook ([`WebhookSimulatorPanel.tsx`](../frontend/src/components/dashboard/WebhookSimulatorPanel.tsx)) hỗ trợ test bắn trùng (`sendCount` 1–5), sai chữ ký (`401`), quá hạn timestamp (`401`).
  - Khu vực 2: Bảng theo dõi hóa đơn auto-polling mỗi 3 giây ([`InvoiceTable.tsx`](../frontend/src/components/dashboard/InvoiceTable.tsx)).
  - Khu vực 3: Bảng Audit Log Webhook có lọc theo trạng thái và nút **Replay** cho các event `DEAD_LETTER` ([`WebhookAuditTable.tsx`](../frontend/src/components/dashboard/WebhookAuditTable.tsx)).
  - Đã tách riêng lỗi thao tác (`createError`, `actionError`) khỏi lỗi polling (`error`) trong [`useInvoices.ts`](../frontend/src/hooks/useInvoices.ts) và [`useWebhookAudit.ts`](../frontend/src/hooks/useWebhookAudit.ts) để vòng polling 3s không làm mất thông báo lỗi của người dùng.
- **Chuẩn hóa hệ thống:** Hợp đồng JSON thống nhất [`ApiResponse<T>`](../docs/SDA.md) + [`GlobalExceptionHandler.java`](../backend/src/main/java/com/Minh/backend/exception/GlobalExceptionHandler.java), tài liệu hóa đồng bộ tại [`API_CONTRACT.md`](../docs/API_CONTRACT.md), và quy trình bắt buộc **Spec-First -> Gen Code -> Gen Test -> Regression Check** tại [`AGENT_RULES.md`](../AGENT_RULES.md).

---

## 3. Danh sách API đã triển khai

| Nhóm | Method & Path | Mô tả | Status trả về |
| :--- | :--- | :--- | :--- |
| Health | `GET /api/v1/health` | Kiểm tra tình trạng Backend | `200 OK` |
| Webhook | `POST /api/v1/webhooks/{provider}` | Tiếp nhận webhook (`sepay` / `payos`) | `202 Accepted` / `401` / `400` |
| Invoices | `POST /api/v1/invoices` | Tạo hóa đơn mẫu | `201 Created` / `400` |
| Invoices | `GET /api/v1/invoices` | Danh sách hóa đơn phân trang (`status` optional) | `200 OK` |
| Simulator | `POST /api/v1/simulator/sign-and-send` | Ký HMAC hộ & bắn giả lập 1–5 lần | `200 OK` / `400` |
| Admin | `GET /api/v1/admin/webhooks` | Audit log webhook phân trang (`status`, `provider` optional) | `200 OK` |
| Admin | `POST /api/v1/admin/webhooks/{id}/replay` | Replay event đang ở trạng thái `DEAD_LETTER` | `202 Accepted` / `400` / `404` |
| OpenAPI | `GET /swagger-ui.html`, `GET /v3/api-docs` | Giao diện Swagger UI & OpenAPI 3 JSON | `302` / `200 OK` |

---

## 4. Kết quả Kiểm thử & Xác minh Hạ tầng

| Hạng mục | Lệnh / Công cụ kiểm tra | Kết quả thực tế |
| :--- | :--- | :--- |
| **Backend Unit & Integration Tests** | `mvn test` (trên H2 `MODE=MySQL` + Mockito + MockMvc; `WebhookIdempotencyService` stub in-memory trong integration test) | **28/28 tests passed**, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`) |
| **Frontend TypeCheck, Unit/UI Tests & Build** | `npm run check` (`tsc --noEmit` + `vitest run` + `vite build`) | **9 test files / 14/14 tests passed**, typecheck & production build thành công |
| **Redis 7 Docker** | `docker compose up -d` & `docker exec webhook-engine-redis redis-cli ping` | Container `webhook-engine-redis` đang chạy cổng `6379`, trả về `PONG` |

---

## 5. Các điểm chưa làm (Đề xuất cho các Pha tiếp theo)

1. **Bảo mật Admin & Simulator APIs:**
   - Tích hợp Spring Security + JWT Bearer Token cho `/api/v1/invoices` và `/api/v1/admin/**`.
   - Giới hạn `SimulatorController` chỉ bật ở profile `@Profile({"dev", "local"})` để không tồn tại trên môi trường Production.
2. **Mở rộng UI & Đối soát:**
   - Bổ sung API `GET /api/v1/invoices/{id}/transactions` và modal xem lịch sử `payment_transactions` của từng hóa đơn trên Dashboard.
   - Nâng cấp cập nhật trạng thái bằng WebSocket/SSE thay cho polling 3s.
3. **Integration Test với Hạ tầng thật:**
   - Bổ sung Testcontainers (MySQL 8 + Redis 7) để test trực tiếp Flyway migration và Redis `SETNX` TTL thật trong CI/CD.
