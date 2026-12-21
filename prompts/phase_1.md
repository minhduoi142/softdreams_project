Tôi muốn khởi động tính năng đầu tiên cho dự án theo đúng quy trình 5 bước trong `AGENT_RULES.md`. Hãy đọc kỹ ngữ cảnh dự án dưới đây và thực hiện **Bước 1 (Tạo tài liệu SDD)** trước, sau đó DỪNG LẠI chờ tôi duyệt rồi mới viết code:

### 1. NGỮ CẢNH DỰ ÁN (PROJECT CONTEXT)
- **Tên dự án:** Idempotent Payment & Invoice Webhook Engine (Hệ thống tiếp nhận Webhook thanh toán & gạch nợ hóa đơn tự động, chống trùng lặp và chịu lỗi cao).
- **Mục tiêu:** Nhận thông báo biến động số dư (Webhook) từ các cổng thanh toán/ngân hàng (như SePay, PayOS), xác thực tính toàn vẹn dữ liệu, đảm bảo tính lũy đẳng (gửi trùng không cộng tiền 2 lần) và xử lý gạch nợ hóa đơn bất đồng bộ.
- **Hạ tầng & Tech Stack thực tế (Bắt buộc tuân thủ):**
  - **Backend (`backend/`):** Java 21, Spring Boot 3.x, Spring Data JPA, **MySQL 8.x local** (`jdbc:mysql://localhost:3306/webhook_engine`), **Redis 7 trên Docker** (`localhost:6379`), **JobRunr** (Background Job & Retry), **Flyway** quản lý migration.
  - **Frontend (`frontend/`):** React TypeScript (Vite) dùng làm Dashboard vận hành nhỏ để tạo hóa đơn mẫu, giả lập bắn webhook (bao gồm bắn trùng/sai chữ ký), theo dõi trạng thái hóa đơn và xem danh sách các event lỗi (`DEAD_LETTER`) để replay.

### 2. YÊU CẦU TÍNH NĂNG PHA 1 & PHA 2: `webhook-ingestion-and-invoice-settlement`
Hãy tạo file đặc tả `docs/sdd/webhook-ingestion-and-invoice-settlement.md` dựa theo `docs/SDD_TEMPLATE.md` bao gồm đầy đủ 4 phần sau:

1. **Mục tiêu & Business Rules (Luật nghiệp vụ & Bảo mật):**
   - **Xác thực chữ ký & Chống Replay Attack:** Kiểm tra header `X-Timestamp` (chặn nếu lệch quá 300 giây) và `X-Signature` bằng thuật toán `HMAC-SHA256(timestamp + "." + rawBody, secretKey)` dùng `MessageDigest.isEqual()`. Sai trả lỗi `401 Unauthorized` qua `ApiResponse`.
   - **Chống trùng lặp 2 lớp (2-Layer Idempotency):**
     - *Lớp 1 (Redis):* `SETNX` key `webhook:idemp:{provider}:{eventId}` với TTL 24 giờ.
     - *Lớp 2 (MySQL):* Ràng buộc `UNIQUE(provider, event_id)` trên bảng `webhook_events`, bắt `DataIntegrityViolationException`.
     - Dù request mới hay trùng đều trả về HTTP `202 Accepted` (bọc trong `ApiResponse<WebhookAckResponse>`) để đối tác ngừng retry.
   - **Xử lý bất đồng bộ & State Machine (JobRunr):**
     - Lưu raw payload vào `webhook_events` (`PENDING`), đẩy job vào **JobRunr** (`retries = 5`).
     - Nghiệp vụ gạch nợ hóa đơn dùng `BigDecimal`: hỗ trợ thanh toán một phần (`PARTIAL`), thanh toán đủ (`PAID`), thanh toán thừa (`PAID` + ghi nhận `overpaid_amount`).
     - Phân loại lỗi: Lỗi tạm thời/Optimistic Lock (`@Version`) -> ném exception để JobRunr tự retry theo Exponential Backoff; Lỗi nghiệp vụ không thể tự sửa (mã hóa đơn không tồn tại hoặc đã `CANCELLED`) -> chuyển thẳng sang `DEAD_LETTER`, không retry.

2. **Database Schema (Chuẩn cú pháp MySQL 8.x cho Flyway `V1__init_schema.sql`):**
   - Dùng `BIGINT AUTO_INCREMENT`, `JSON`, `DECIMAL(18,2)`, `DATETIME(6)`, `ENGINE=InnoDB`.
   - Thiết kế chi tiết 3 bảng: `webhook_events`, `invoices` (có cột `version BIGINT` cho `@Version`), và `payment_transactions`.

3. **API Contract & TypeScript Types (Tuân thủ `ApiResponse<T>` trong `docs/SDA.md`):**
   - `POST /api/v1/webhooks/{provider}`: Nhận webhook từ đối tác (Headers: `X-Event-Id`, `X-Timestamp`, `X-Signature`).
   - `POST /api/v1/invoices` & `GET /api/v1/invoices`: Tạo và xem danh sách hóa đơn mẫu.
   - `POST /api/v1/simulator/sign-and-send`: API tiện ích cho Frontend/Swagger giả lập đối tác ký HMAC và bắn webhook (có cờ hỗ trợ bắn sai chữ ký hoặc bắn trùng).
   - `GET /api/v1/admin/webhooks` & `POST /api/v1/admin/webhooks/{id}/replay`: Xem danh sách webhook và kích hoạt chạy lại thủ công các event `DEAD_LETTER`.
   - Định nghĩa đầy đủ các TypeScript Interfaces tương ứng cho Frontend.

4. **UI Components & User Flow (React TypeScript):**
   - Thiết kế màn hình Dashboard gồm 3 khu vực: (1) Tạo hóa đơn & Giả lập bắn Webhook, (2) Bảng theo dõi Hóa đơn real-time/polling, (3) Bảng Audit Log Webhook & nút Replay cho `DEAD_LETTER`.

Hãy tạo file `docs/sdd/webhook-ingestion-and-invoice-settlement.md` ngay bây giờ và dừng lại chờ tôi review trước khi chuyển sang Bước 2 (Backend Implementation).