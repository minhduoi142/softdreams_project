# SDD: Webhook Ingestion & Invoice Settlement

> **Trạng thái:** Approved  
> **Ngày tạo:** 2026-12-16  
> **Tính năng:** `webhook-ingestion-and-invoice-settlement` (Pha 1 & Pha 2)  
> **File liên quan:** [`docs/SDA.md`](../SDA.md), [`docs/API_CONTRACT.md`](../API_CONTRACT.md), [`AGENT_RULES.md`](../../AGENT_RULES.md)

---

## 1. Mục tiêu & Business Rules

### 1.1. Mục tiêu
Xây dựng lõi **Idempotent Payment & Invoice Webhook Engine** có khả năng:
1. Tiếp nhận Webhook biến động số dư từ các cổng thanh toán (`SEPAY`, `PAYOS`) với cơ chế xác thực chữ ký HMAC-SHA256 và chống Replay Attack.
2. Đảm bảo tính **lũy đẳng 2 lớp (2-Layer Idempotency)** qua Redis và MySQL để không bao giờ gạch nợ trùng lặp dù đối tác gửi cùng một event nhiều lần hoặc đồng thời (concurrent requests).
3. Xử lý gạch nợ hóa đơn bất đồng bộ bằng **JobRunr** với cơ chế Retry có kiểm soát (`retries = 5`), phân tách lỗi tạm thời (retry) và lỗi nghiệp vụ bất khả kháng (`DEAD_LETTER` + hỗ trợ Replay thủ công).
4. Cung cấp Dashboard React TypeScript để tạo hóa đơn mẫu, giả lập bắn webhook (hợp lệ / bắn trùng / sai chữ ký / hết hạn timestamp), theo dõi hóa đơn gần thời gian thực và Replay các event `DEAD_LETTER`.

### 1.2. Phạm vi (Scope)
- **In-scope:**
  - Flyway schema migration `V1__init_schema.sql` trên **MySQL 8.x** (`jdbc:mysql://localhost:3306/webhook_engine`).
  - Tích hợp **Redis 7** (`localhost:6379`) cho lớp Idempotency nhanh (`SETNX`, TTL 24h).
  - Tích hợp **JobRunr** (`retries = 5`) xử lý bất đồng bộ, cập nhật `invoices` (`BigDecimal`, `@Version`) và ghi `payment_transactions`.
  - APIs: Webhook ingestion, Invoice CRUD mẫu, Simulator sign-and-send, Admin Webhook audit & replay.
  - Frontend Dashboard 3 khu vực theo chuẩn `frontend/AGENT_RULES.md`.
- **Out-of-scope:**
  - Chưa tích hợp Spring Security / JWT login cho Dashboard (sẽ thực hiện ở pha riêng nếu cần bảo vệ admin APIs).
  - Chưa tích hợp WebSocket/SSE (Dashboard dùng polling định kỳ có thể bật/tắt).

### 1.3. Business Rules & Bảo mật

#### A. Xác thực chữ ký & Chống Replay Attack
Áp dụng cho `POST /api/v1/webhooks/{provider}`:
1. **Provider hợp lệ:** Hỗ trợ `SEPAY`, `PAYOS` (không phân biệt hoa/thường trên path; nếu không hợp lệ -> `400 Bad Request`).
2. **Headers bắt buộc:**
   - `X-Event-Id`: Mã sự kiện duy nhất phía đối tác (non-blank, tối đa 128 ký tự). Thiếu -> `400 Bad Request`.
   - `X-Timestamp`: Unix epoch seconds (kiểu số nguyên `long`). Thiếu hoặc sai định dạng -> `401 Unauthorized`.
   - `X-Signature`: Chuỗi hex chữ thường của HMAC-SHA256. Thiếu -> `401 Unauthorized`.
3. **Chống Replay Attack (Timestamp Window):**
   - Tính `diff = Math.abs(Instant.now().getEpochSecond() - requestTimestamp)`.
   - Nếu `diff > 300` (lệch quá 5 phút ở cả quá khứ lẫn tương lai) -> từ chối ngay với HTTP `401 Unauthorized` (`ApiResponse<Void>`).
4. **Xác thực chữ ký HMAC-SHA256:**
   - Đọc **raw body string chính xác** từ HTTP request (trước khi deserialize JSON để không bị sai khác format khoảng trắng/thứ tự key).
   - Chuỗi cần ký: `signingPayload = X-Timestamp + "." + rawBody`.
   - Tính `expectedSignature = Hex(HMAC-SHA256(signingPayload, providerSecretKey))` (dạng lowercase hex).
   - So sánh constant-time bằng `MessageDigest.isEqual(expectedBytes, actualBytes)` để chống timing attack.
   - Nếu sai chữ ký -> trả HTTP `401 Unauthorized` (`ApiResponse<Void>`).
   - **Thứ tự thực thi:** Bắt buộc kiểm tra `X-Timestamp` và `X-Signature` **TRƯỚC** khi ghi nhận Idempotency vào Redis/MySQL để tránh attacker làm rác cache/DB bằng request giả mạo.

#### B. Chống trùng lặp 2 lớp (2-Layer Idempotency)
1. **Lớp 1 — Redis Fast Gate (`SETNX`):**
   - Key chuẩn: `webhook:idemp:{PROVIDER}:{eventId}` (ví dụ: `webhook:idemp:SEPAY:evt_12345`).
   - Gọi `SETNX` kèm `TTL = 24 giờ` (`setIfAbsent(key, "1", Duration.ofHours(24))`).
   - Nếu `false` (key đã tồn tại) -> xác định là request trùng (`duplicate = true`), **KHÔNG** insert DB, **KHÔNG** đẩy JobRunr -> trả ngay `202 Accepted` với `ApiResponse<WebhookAckResponse>` (`status: "DUPLICATE_IGNORED"`, `duplicate: true`).
2. **Lớp 2 — MySQL Persistent Guard (`UNIQUE(provider, event_id)`):**
   - Khi Redis cho qua (event mới, hoặc key Redis đã hết hạn 24h / bị evict), thực hiện `INSERT` bản ghi vào `webhook_events` với trạng thái `PENDING`.
   - Nếu MySQL ném `DataIntegrityViolationException` do trùng `(provider, event_id)` -> catch exception, xem là request trùng (`duplicate = true`), trả `202 Accepted` (`status: "DUPLICATE_IGNORED"`, `duplicate: true`).
   - Nếu `INSERT` thất bại do lỗi kỹ thuật khác (mất kết nối DB...) -> xóa key Redis vừa set (`redisTemplate.delete(key)`) rồi ném lỗi `500` để đối tác gửi lại sau mà không bị kẹt bởi key Redis mồ côi.
3. **HTTP Status trả về cho đối tác:**
   - Cả event mới (`ACCEPTED`) và event trùng (`DUPLICATE_IGNORED`) đều trả về **HTTP `202 Accepted`** bọc trong `ApiResponse<WebhookAckResponse>` để đối tác dừng retry.

#### C. Xử lý bất đồng bộ & State Machine (JobRunr)
1. **Trạng thái `webhook_events.status`:**
   - `PENDING`: Vừa lưu vào DB, đang chờ JobRunr xử lý (hoặc vừa được admin bấm Replay).
   - `PROCESSING`: Worker JobRunr đang thực thi gạch nợ.
   - `PROCESSED`: Gạch nợ và ghi `payment_transactions` thành công.
   - `DEAD_LETTER`: Thất bại do lỗi nghiệp vụ không thể tự sửa hoặc đã hết 5 lần retry của JobRunr.
2. **Cơ chế JobRunr (`retries = 5`):**
   - Ngay sau khi lưu `webhook_events` thành công ở trạng thái `PENDING`, enqueue background job vào JobRunr (`BackgroundJob.enqueue(...)`) và lưu `jobId` (nếu có).
   - Job method gắn `@Job(name = "Process webhook event %0", retries = 5)` sử dụng Exponential Backoff của JobRunr.
3. **Nghiệp vụ gạch nợ hóa đơn (`BigDecimal`, scale = 2, `RoundingMode.HALF_UP`):**
   - Payload JSON chuẩn trong `raw_payload`:
     ```json
     {
       "invoiceCode": "INV-2026-001",
       "amount": 150000.00,
       "transactionRef": "FT26350123456"
     }
     ```
   - Tìm `Invoice` theo `invoiceCode`:
     - Không tồn tại -> **Lỗi không thể tự sửa** -> chuyển `webhook_events` sang `DEAD_LETTER`, ghi `errorMessage`, không retry.
     - `invoice.status == CANCELLED` -> **Lỗi không thể tự sửa** -> chuyển `webhook_events` sang `DEAD_LETTER`, ghi `errorMessage`, không retry.
   - Kiểm tra `amount > 0` (`amount.compareTo(BigDecimal.ZERO) > 0`): nếu `<= 0` -> chuyển thẳng `DEAD_LETTER`, không retry.
   - Kiểm tra chống trùng gạch nợ mức transaction: nếu đã tồn tại `payment_transactions` với `webhook_event_id` -> chuyển `webhook_events` sang `PROCESSED` (idempotent safe).
   - Tính toán số dư (`BigDecimal`):
     - `newPaidAmount = invoice.paidAmount.add(amount)`
     - Nếu `newPaidAmount < invoice.totalAmount`:
       - `invoice.paidAmount = newPaidAmount`
       - `invoice.overpaidAmount = BigDecimal.ZERO`
       - `invoice.status = PARTIAL`
     - Nếu `newPaidAmount == invoice.totalAmount`:
       - `invoice.paidAmount = newPaidAmount`
       - `invoice.overpaidAmount = BigDecimal.ZERO`
       - `invoice.status = PAID`
     - Nếu `newPaidAmount > invoice.totalAmount` (thanh toán thừa / thanh toán thêm khi đã `PAID`):
       - `invoice.paidAmount = newPaidAmount`
       - `invoice.overpaidAmount = newPaidAmount.subtract(invoice.totalAmount)`
       - `invoice.status = PAID`
   - Lưu `Invoice` (kích hoạt JPA `@Version` Optimistic Locking) và tạo 1 bản ghi `PaymentTransaction` (`balanceAfter = newPaidAmount`), cập nhật `webhook_events.status = PROCESSED`, `processedAt = Instant.now()`.
4. **Phân loại lỗi trong JobRunr Worker:**
   - **Lỗi không thể tự sửa (`NonRetryableWebhookException`):** Sai JSON schema, thiếu `invoiceCode`, `amount <= 0`, không tìm thấy hóa đơn, hóa đơn đã `CANCELLED`. Worker **bắt lỗi**, cập nhật `webhook_events` -> `DEAD_LETTER` (`errorMessage`, `processedAt`) và **return bình thường** để JobRunr không retry vô ích.
   - **Lỗi tạm thời (`OptimisticLockingFailureException`, `TransientDataAccessException`, ...):** Worker tăng `retryCount`, cập nhật `errorMessage`, và **ném exception ra ngoài** để JobRunr thực hiện retry theo Exponential Backoff (tối đa 5 lần). Nếu ở lần thử cuối vẫn thất bại, dùng `JobServerFilter` hoặc kiểm tra `retryCount` để chuyển trạng thái `webhook_events` sang `DEAD_LETTER`.
5. **Replay thủ công (`POST /api/v1/admin/webhooks/{id}/replay`):**
   - Chỉ cho phép replay khi `webhook_events.status == DEAD_LETTER` (nếu trạng thái khác -> trả `400 Bad Request`).
   - Đặt lại `status = PENDING`, xóa `errorMessage` (hoặc giữ lịch sử lần lỗi trước và reset `retryCount = 0`), enqueue lại vào JobRunr -> trả `202 Accepted`.

---

## 2. Database Schema (MySQL 8.x — Flyway `V1__init_schema.sql`)

```sql
-- V1__init_schema.sql
-- Target: MySQL 8.x (database: webhook_engine)

CREATE TABLE invoices (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    invoice_code    VARCHAR(64)     NOT NULL,
    customer_name   VARCHAR(150)    NOT NULL,
    total_amount    DECIMAL(18, 2)  NOT NULL,
    paid_amount     DECIMAL(18, 2)  NOT NULL DEFAULT 0.00,
    overpaid_amount DECIMAL(18, 2)  NOT NULL DEFAULT 0.00,
    status          VARCHAR(20)     NOT NULL DEFAULT 'UNPAID',
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      DATETIME(6)     NOT NULL,
    updated_at      DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_invoices_invoice_code UNIQUE (invoice_code),
    INDEX idx_invoices_status_created (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE webhook_events (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    provider        VARCHAR(32)     NOT NULL,
    event_id        VARCHAR(128)    NOT NULL,
    raw_payload     JSON            NOT NULL,
    signature       VARCHAR(256)    NOT NULL,
    event_timestamp BIGINT          NOT NULL,
    status          VARCHAR(20)     NOT NULL DEFAULT 'PENDING',
    retry_count     INT             NOT NULL DEFAULT 0,
    error_message   TEXT            NULL,
    job_id          VARCHAR(64)     NULL,
    processed_at    DATETIME(6)     NULL,
    created_at      DATETIME(6)     NOT NULL,
    updated_at      DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_webhook_provider_event UNIQUE (provider, event_id),
    INDEX idx_webhook_status_created (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE payment_transactions (
    id               BIGINT          NOT NULL AUTO_INCREMENT,
    invoice_id       BIGINT          NOT NULL,
    webhook_event_id BIGINT          NOT NULL,
    provider         VARCHAR(32)     NOT NULL,
    external_tx_ref  VARCHAR(128)    NULL,
    amount           DECIMAL(18, 2)  NOT NULL,
    balance_after    DECIMAL(18, 2)  NOT NULL,
    created_at       DATETIME(6)     NOT NULL,
    updated_at       DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_tx_webhook_event UNIQUE (webhook_event_id),
    CONSTRAINT fk_tx_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_tx_webhook_event FOREIGN KEY (webhook_event_id) REFERENCES webhook_events (id),
    INDEX idx_tx_invoice_created (invoice_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

### 2.1. Quan hệ & Ràng buộc chính
- `invoices` (1) — (N) `payment_transactions` qua `payment_transactions.invoice_id`.
- `webhook_events` (1) — (0..1) `payment_transactions` qua `UNIQUE(webhook_event_id)` (bảo vệ tầng DB chống gạch nợ lặp).
- `invoices.version` ánh xạ `@Version` trong JPA Entity để bảo vệ khi 2 webhook khác nhau cùng thanh toán vào 1 hóa đơn tại một thời điểm.

---

## 3. API Contract & TypeScript Types

Tất cả endpoint đều trả về bọc trong chuẩn `ApiResponse<T>` (`status`, `message`, `data`, `timestamp`, `errors`) theo [`docs/SDA.md`](../SDA.md).

### 3.1. `POST /api/v1/webhooks/{provider}`
- **Mô tả:** Tiếp nhận webhook biến động số dư từ cổng thanh toán (`sepay` hoặc `payos`).
- **Headers bắt buộc:**
  - `X-Event-Id`: string (vd: `"evt_20261216_001"`)
  - `X-Timestamp`: string epoch seconds (vd: `"1797404270"`)
  - `X-Signature`: string lowercase hex HMAC-SHA256 của `"{X-Timestamp}.{rawBody}"`
- **Request Body JSON:**
```json
{
  "invoiceCode": "INV-2026-001",
  "amount": 500000.00,
  "transactionRef": "FT26350998877"
}
```
- **Response (`202 Accepted`) — Event mới hoặc Trùng:**
```json
{
  "status": 202,
  "message": "Webhook accepted for asynchronous processing",
  "data": {
    "webhookEventId": 101,
    "provider": "SEPAY",
    "eventId": "evt_20261216_001",
    "ackStatus": "ACCEPTED",
    "duplicate": false
  },
  "timestamp": "2026-12-16T06:44:46.123Z",
  "errors": null
}
```
*(Khi trùng lặp: `webhookEventId` là `null` nếu bị chặn ở Redis hoặc id DB hiện có, `ackStatus: "DUPLICATE_IGNORED"`, `duplicate: true`, HTTP vẫn là `202 Accepted`)*
- **Mã lỗi:**
  - `400 Bad Request`: Provider không hỗ trợ hoặc thiếu `X-Event-Id`.
  - `401 Unauthorized`: Thiếu/sai `X-Timestamp`, timestamp lệch quá 300s, hoặc sai `X-Signature`.

---

### 3.2. `POST /api/v1/invoices` & `GET /api/v1/invoices`

#### `POST /api/v1/invoices`
- **Mô tả:** Tạo hóa đơn mẫu để kiểm thử gạch nợ.
- **Request Body JSON:**
```json
{
  "invoiceCode": "INV-2026-001",
  "customerName": "Nguyen Van A",
  "totalAmount": 1000000.00
}
```
- **Response (`201 Created`):**
```json
{
  "status": 201,
  "message": "Invoice created successfully",
  "data": {
    "id": 1,
    "invoiceCode": "INV-2026-001",
    "customerName": "Nguyen Van A",
    "totalAmount": 1000000.00,
    "paidAmount": 0.00,
    "overpaidAmount": 0.00,
    "status": "UNPAID",
    "version": 0,
    "createdAt": "2026-12-16T06:44:46.123Z",
    "updatedAt": "2026-12-16T06:44:46.123Z"
  },
  "timestamp": "2026-12-16T06:44:46.123Z",
  "errors": null
}
```
- **Mã lỗi:** `400 Bad Request` (validation `@Valid` hoặc trùng `invoiceCode`).

#### `GET /api/v1/invoices`
- **Mô tả:** Lấy danh sách hóa đơn phân trang (`PageRequestDTO`: `page`, `size`, `sortBy`, `sortDir`, kèm filter tùy chọn `status`).
- **Response (`200 OK`):** `ApiResponse<PageResponse<InvoiceResponse>>`.

---

### 3.3. `POST /api/v1/simulator/sign-and-send`
- **Mô tả:** API tiện ích cho Frontend/Swagger giả lập đối tác tạo payload JSON, ký HMAC-SHA256 bằng secret key của provider (hoặc cố tình làm sai theo cờ cấu hình) và gửi sang endpoint `POST /api/v1/webhooks/{provider}`.
- **Request Body JSON:**
```json
{
  "provider": "SEPAY",
  "eventId": "evt_sim_001",
  "invoiceCode": "INV-2026-001",
  "amount": 500000.00,
  "transactionRef": "FT-SIM-001",
  "invalidSignature": false,
  "expiredTimestamp": false,
  "sendCount": 1
}
```
*(Ghi chú: `sendCount` mặc định `1`, tối đa `5` — nếu đặt `>= 2` sẽ bắn tuần tự/song song cùng `eventId` để demo khả năng chống trùng 2 lớp ngay trên UI).*
- **Response (`200 OK`):**
```json
{
  "status": 200,
  "message": "Simulation executed",
  "data": {
    "provider": "SEPAY",
    "eventId": "evt_sim_001",
    "generatedTimestamp": "1797404270",
    "generatedSignature": "a3f1...9c",
    "attempts": [
      {
        "attemptNumber": 1,
        "httpStatus": 202,
        "message": "Webhook accepted for asynchronous processing",
        "ackStatus": "ACCEPTED",
        "duplicate": false
      }
    ]
  },
  "timestamp": "2026-12-16T06:44:46.123Z",
  "errors": null
}
```

---

### 3.4. `GET /api/v1/admin/webhooks` & `POST /api/v1/admin/webhooks/{id}/replay`

#### `GET /api/v1/admin/webhooks`
- **Mô tả:** Xem danh sách audit log các webhook event phân trang (`PageRequestDTO` + optional filter `status`, `provider`).
- **Response (`200 OK`):** `ApiResponse<PageResponse<WebhookEventResponse>>`.

#### `POST /api/v1/admin/webhooks/{id}/replay`
- **Mô tả:** Kích hoạt chạy lại thủ công 1 webhook event đang ở trạng thái `DEAD_LETTER`.
- **Response (`202 Accepted`):**
```json
{
  "status": 202,
  "message": "Webhook event queued for replay",
  "data": {
    "id": 15,
    "provider": "SEPAY",
    "eventId": "evt_dead_001",
    "rawPayload": "{\"invoiceCode\":\"INV-MISSING\",\"amount\":100000.00}",
    "status": "PENDING",
    "retryCount": 0,
    "errorMessage": null,
    "jobId": "b8c9d0e1-...",
    "processedAt": null,
    "createdAt": "2026-12-16T06:40:00.000Z",
    "updatedAt": "2026-12-16T06:45:00.000Z"
  },
  "timestamp": "2026-12-16T06:45:00.000Z",
  "errors": null
}
```
- **Mã lỗi:** `404 Not Found` (không tồn tại `id`), `400 Bad Request` (event không ở trạng thái `DEAD_LETTER`).

---

### 3.5. Java DTOs (Backend) & TypeScript Interfaces (Frontend)

```java
// Backend: com.Minh.backend.dto.request
// CreateInvoiceRequest: invoiceCode (@NotBlank, @Size(max=64)), customerName (@NotBlank, @Size(max=150)), totalAmount (@NotNull, @DecimalMin("0.01"))
// WebhookPayloadRequest: invoiceCode (String), amount (BigDecimal), transactionRef (String)
// SimulatorSendRequest: provider (@NotNull PaymentProvider), eventId (@NotBlank), invoiceCode (@NotBlank), amount (@NotNull @DecimalMin("-1000000000.00")), transactionRef (String), invalidSignature (boolean), expiredTimestamp (boolean), sendCount (@Min(1) @Max(5) Integer = 1)

// Backend: com.Minh.backend.dto.response
// WebhookAckResponse: Long webhookEventId, String provider, String eventId, String ackStatus, boolean duplicate
// InvoiceResponse: Long id, String invoiceCode, String customerName, BigDecimal totalAmount, BigDecimal paidAmount, BigDecimal overpaidAmount, String status, Long version, Instant createdAt, Instant updatedAt
// WebhookEventResponse: Long id, String provider, String eventId, String rawPayload, String status, int retryCount, String errorMessage, String jobId, Instant processedAt, Instant createdAt, Instant updatedAt
// SimulatorAttemptResult: int attemptNumber, int httpStatus, String message, String ackStatus, boolean duplicate
// SimulatorSendResponse: String provider, String eventId, String generatedTimestamp, String generatedSignature, List<SimulatorAttemptResult> attempts
```

```typescript
// Frontend: src/types/invoice.types.ts
export type InvoiceStatus = 'UNPAID' | 'PARTIAL' | 'PAID' | 'CANCELLED';

export interface CreateInvoiceRequest {
  invoiceCode: string;
  customerName: string;
  totalAmount: number;
}

export interface InvoiceResponse {
  id: number;
  invoiceCode: string;
  customerName: string;
  totalAmount: number;
  paidAmount: number;
  overpaidAmount: number;
  status: InvoiceStatus;
  version: number;
  createdAt: string;
  updatedAt: string;
}
```

```typescript
// Frontend: src/types/webhook.types.ts
export type PaymentProvider = 'SEPAY' | 'PAYOS';
export type WebhookEventStatus = 'PENDING' | 'PROCESSING' | 'PROCESSED' | 'DEAD_LETTER';
export type WebhookAckStatus = 'ACCEPTED' | 'DUPLICATE_IGNORED';

export interface WebhookAckResponse {
  webhookEventId: number | null;
  provider: PaymentProvider;
  eventId: string;
  ackStatus: WebhookAckStatus;
  duplicate: boolean;
}

export interface WebhookEventResponse {
  id: number;
  provider: PaymentProvider;
  eventId: string;
  rawPayload: string;
  status: WebhookEventStatus;
  retryCount: number;
  errorMessage: string | null;
  jobId: string | null;
  processedAt: string | null;
  createdAt: string;
  updatedAt: string;
}
```

```typescript
// Frontend: src/types/simulator.types.ts
import { PaymentProvider, WebhookAckStatus } from './webhook.types';

export interface SimulatorSendRequest {
  provider: PaymentProvider;
  eventId: string;
  invoiceCode: string;
  amount: number;
  transactionRef?: string;
  invalidSignature: boolean;
  expiredTimestamp: boolean;
  sendCount: number;
}

export interface SimulatorAttemptResult {
  attemptNumber: number;
  httpStatus: number;
  message: string;
  ackStatus: WebhookAckStatus | null;
  duplicate: boolean;
}

export interface SimulatorSendResponse {
  provider: PaymentProvider;
  eventId: string;
  generatedTimestamp: string;
  generatedSignature: string;
  attempts: SimulatorAttemptResult[];
}
```

---

## 4. UI Components & User Flow (React TypeScript)

### 4.1. Cấu trúc Files phía Frontend
- `src/types/`: `invoice.types.ts`, `webhook.types.ts`, `simulator.types.ts` (kế thừa `api.types.ts`).
- `src/services/`:
  - `invoiceService.ts`: `createInvoice`, `getInvoices`
  - `webhookAdminService.ts`: `getWebhooks`, `replayWebhook`
  - `simulatorService.ts`: `signAndSend`
- `src/hooks/`:
  - `useInvoices.ts`: Quản lý danh sách hóa đơn, phân trang, auto-polling (3s), và hàm tạo hóa đơn.
  - `useWebhookAudit.ts`: Quản lý danh sách `webhook_events`, filter theo `status`, auto-polling (3s), và action `replayWebhook`.
  - `useWebhookSimulator.ts`: Quản lý trạng thái gửi giả lập, loading, kết quả từng lần attempt, error.
- `src/components/`:
  - `common/StatusBadge.tsx`: Badge hiển thị màu trực quan cho `InvoiceStatus` và `WebhookEventStatus`.
  - `dashboard/InvoiceCreateForm.tsx`: Form tạo hóa đơn mẫu.
  - `dashboard/WebhookSimulatorPanel.tsx`: Form cấu hình provider, eventId (nút sinh ID mới), invoiceCode, amount, toggles (`Sai chữ ký`, `Timestamp quá hạn`, `Gửi trùng N lần`) + panel hiển thị kết quả từng attempt.
  - `dashboard/InvoiceTable.tsx`: Bảng danh sách hóa đơn kèm thanh polling indicator (`Auto-refresh 3s`) và nút Refresh.
  - `dashboard/WebhookAuditTable.tsx`: Bảng audit log kèm bộ lọc `status`, xem `errorMessage`/`rawPayload`, và nút **Replay** cho dòng `DEAD_LETTER`.
- `src/pages/DashboardPage.tsx`: Gom 3 khu vực trên thành Dashboard vận hành gọn gàng (gắn vào `App.tsx`).

### 4.2. Luồng người dùng (User Flow)
1. **Tạo hóa đơn mẫu:** Người dùng nhập `INV-001`, tên khách hàng, số tiền `1,000,000` -> nhấn **Tạo hóa đơn** -> `useInvoices` gọi `invoiceService.createInvoice` -> danh sách hóa đơn cập nhật ngay trạng thái `UNPAID`.
2. **Giả lập thanh toán hợp lệ / một phần / thừa:** Chọn `SEPAY`, nhập `INV-001`, số tiền `400,000` -> nhấn **Ký & Gửi Webhook** -> Backend trả `202 Accepted` -> JobRunr xử lý bất đồng bộ -> bảng hóa đơn tự polling sau tối đa 3s chuyển sang `PARTIAL` (`paidAmount = 400,000`), bảng Audit Log hiện `PROCESSED`.
3. **Giả lập bắn trùng (Idempotency):** Giữ nguyên `eventId` hoặc chọn `sendCount = 2` -> lần 1 `ACCEPTED`, lần 2 `DUPLICATE_IGNORED` (`duplicate = true`, HTTP `202`) -> `paidAmount` của hóa đơn **không bị cộng dồn thêm**.
4. **Giả lập tấn công / lỗi chữ ký:** Bật cờ `Sai chữ ký` hoặc `Timestamp quá hạn` -> nhận `401 Unauthorized` -> hiển thị cảnh báo lỗi rõ ràng trên Simulator panel.
5. **Giả lập & Replay `DEAD_LETTER`:** Gửi webhook cho mã hóa đơn chưa tồn tại `INV-999` -> JobRunr đẩy vào `DEAD_LETTER` kèm `errorMessage` -> người dùng tạo hóa đơn `INV-999` rồi bấm nút **Replay** trên dòng `DEAD_LETTER` -> webhook quay về `PENDING` và được gạch nợ thành `PAID`.

---

## 5. Test Plan & Regression Scope (Kế hoạch Gen Test & Chống Hồi Quy)

### 5.1. Backend Test Cases (`backend/src/test/java/com/Minh/backend/`)
- **Unit Tests:**
  - `WebhookSecurityServiceImplTest`: Verify HMAC-SHA256 hợp lệ, sai chữ ký (`401`), lệch timestamp > 300s (`401`), constant-time compare.
  - `WebhookIngestionServiceImplTest`: Verify Redis `SETNX` hit (`duplicate=true`, không gọi repo/JobRunr), Redis miss + DB insert success (`PENDING` + enqueue JobRunr), Redis miss + `DataIntegrityViolationException` (`duplicate=true`, HTTP 202), DB lỗi khác (rollback Redis key).
  - `WebhookProcessorServiceImplTest`: Verify gạch nợ `BigDecimal` (`PARTIAL`, `PAID`, `overpaidAmount`), hóa đơn không tồn tại -> `DEAD_LETTER` (không ném exception), hóa đơn `CANCELLED` -> `DEAD_LETTER`, `OptimisticLockingFailureException` -> ném lỗi cho JobRunr retry.
  - `InvoiceServiceImplTest` & `WebhookAdminServiceImplTest`: Tạo hóa đơn, trùng mã hóa đơn (`400`), replay hợp lệ (`DEAD_LETTER` -> `PENDING`), replay sai trạng thái (`400`).
- **Controller / Integration Tests:**
  - `WebhookControllerTest`: `POST /api/v1/webhooks/sepay` kiểm tra `202`, `401`, `400`, format `ApiResponse`.
  - `InvoiceControllerTest`: `POST/GET /api/v1/invoices` (`201`, `400` validation errors, `200` `PageResponse`).
  - `WebhookAdminControllerTest` & `SimulatorControllerTest`: `GET /api/v1/admin/webhooks`, `POST /replay` (`202`, `404`, `400`), `POST /api/v1/simulator/sign-and-send`.

### 5.2. Frontend Test Cases (`frontend/src/**/__tests__/`)
- **Service Tests:** `invoiceService.test.ts`, `webhookAdminService.test.ts`, `simulatorService.test.ts`.
- **Hook Tests:** `useInvoices.test.ts`, `useWebhookAudit.test.ts`, `useWebhookSimulator.test.ts` (loading, success, error states, polling cleanup).
- **Component Tests:** `InvoiceCreateForm.test.tsx`, `WebhookSimulatorPanel.test.tsx`, `WebhookAuditTable.test.tsx` (kiểm tra nút Replay chỉ hiện khi `status === 'DEAD_LETTER'`), `DashboardPage.test.tsx`.

### 5.3. Regression Impact Check
- Các thành phần nền tảng hiện hữu cần đảm bảo không bị ảnh hưởng:
  - `HealthCheckController` (`/api/v1/health`), `GlobalExceptionHandler`, `CorsConfig`, `ApiResponse<T>`, `PageResponse<T>`.
- Lệnh kiểm tra hồi quy bắt buộc sau khi hoàn thành từng pha:
  - Backend: `mvn test` (đảm bảo tất cả test cũ + mới đều pass).
  - Frontend: `npm run check` (`tsc --noEmit` + `vitest run` + `vite build`).
