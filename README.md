# Idempotent Payment & Invoice Webhook Engine

Hệ thống tiếp nhận thông báo biến động số dư (Webhook) từ các cổng thanh toán bên thứ 3 (`SEPAY`, `PAYOS`), xác thực chữ ký bảo mật **HMAC-SHA256**, chống trùng lặp đa tầng (**Redis `SETNX` + MySQL `UNIQUE` + Worker Guard**), và gạch nợ hóa đơn bất đồng bộ bằng **JobRunr** với cơ chế Retry & Dead-Letter Replay.

---

## 1. Tech Stack

| Layer | Công nghệ |
| :--- | :--- |
| **Backend** | Java 21, Spring Boot 3.4.3, Spring Data JPA, Springdoc OpenAPI (`2.8.5`) |
| **Database & Migration** | MySQL 8.x (`webhook_engine`), Flyway (`V1__init_schema.sql`) |
| **Cache / Fast Idempotency** | Redis 7 (`redis:7-alpine` trên Docker, cổng `6379`) |
| **Async Worker & DLQ** | JobRunr `7.3.2` (Dashboard cổng `8000`, `retries = 5`) |
| **Frontend** | React 18, TypeScript (Strict), Vite 6, Axios, Vitest |
| **Load Testing** | k6 (`k6/webhook-load-test.js`) |

---

## 2. Kiến trúc Tổng quan & Luồng Xử Lý

### 2.1. Sơ đồ Kiến trúc (System Architecture)

```mermaid
flowchart LR
    Partner["Payment Partner (SePay / PayOS)"] -->|"POST /api/v1/webhooks/{provider}"| Controller["WebhookController"]
    Dashboard["React Dashboard (:5173)"] -->|"Simulator / Invoices / Admin APIs"| BackendAPI["Spring Boot REST API (:8080)"]
    Controller --> Security["WebhookSecurityService (HMAC + ±300s)"]
    Security --> Redis["Redis 7 Docker (:6379) - Layer 1 SETNX"]
    Redis -->|"Cache Miss (New Event)"| MySQL[("MySQL 8 (:3306) - Layer 2 UNIQUE")]
    MySQL -->|"Save PENDING"| JobRunr["JobRunr Background Server (:8000)"]
    JobRunr --> Worker["WebhookProcessingService (BigDecimal + @Version)"]
    Worker -->|"Success"| Ledger[("invoices + payment_transactions")]
    Worker -->|"Non-Retryable / Max Retries"| DLQ["DEAD_LETTER (Manual Replay)"]
```

### 2.2. Sequence Diagram: Ingestion -> Idempotency -> Async Settlement

```mermaid
sequenceDiagram
    autonumber
    actor P as Partner / Simulator
    participant API as WebhookController
    participant SEC as WebhookSecurityService
    participant RED as Redis 7 (SETNX)
    participant DB as MySQL 8 (webhook_events)
    participant JR as JobRunr Worker
    participant INV as MySQL 8 (invoices + transactions)

    P->>API: POST /api/v1/webhooks/{provider} (X-Event-Id, X-Timestamp, X-Signature, rawBody)
    API->>SEC: Verify provider, X-Timestamp (±300s), HMAC-SHA256 (MessageDigest.isEqual)
    alt Invalid timestamp or signature
        SEC-->>P: 401 Unauthorized (ApiResponse)
    end

    SEC->>RED: SETNX webhook:idemp:{provider}:{eventId} (TTL 24h + Jitter)
    alt Key already exists in Redis
        RED-->>P: 202 Accepted (DUPLICATE_IGNORED, duplicate=true)
    else New key in Redis
        RED->>DB: INSERT webhook_events (status=PENDING)
        alt DataIntegrityViolationException (Race / Redis Miss)
            DB-->>P: 202 Accepted (DUPLICATE_IGNORED, duplicate=true)
        else Saved PENDING
            DB->>JR: BackgroundJob.enqueue(processWebhookEvent)
            JR-->>P: 202 Accepted (ACCEPTED, duplicate=false)
        end
    end

    JR->>INV: TX2: Check existsByWebhookEventId -> BigDecimal settle -> @Version saveAndFlush
    alt Settled successfully
        INV->>DB: Update webhook_events -> PROCESSED + Insert payment_transactions
    else NonRetryableWebhookException (Missing/Cancelled Invoice)
        INV->>DB: Update webhook_events -> DEAD_LETTER (No retry)
    else OptimisticLockingFailureException / Transient DB Error
        INV->>DB: Increment retryCount & rethrow for JobRunr Exponential Backoff (max 5)
    end
```

---

## 3. Các Kỹ thuật Chống Lỗi & Bảo Mật Đã Áp Dụng

| Kỹ thuật | Thành phần cài đặt | Mục đích |
| :--- | :--- | :--- |
| **HMAC-SHA256 + Constant-Time Compare** | `HmacSignatureUtil`, `WebhookSecurityServiceImpl` | Xác thực toàn vẹn `rawBody` gốc; dùng `MessageDigest.isEqual()` chống Timing Attack. |
| **Anti-Replay Window (`±300s`)** | `WebhookSecurityServiceImpl` | Chặn gói tin cũ bị đánh cắp gửi lại; kiểm tra trước khi chạm Redis/MySQL. |
| **3-Layer Idempotency** | Redis `SETNX` + MySQL `UNIQUE(provider, event_id)` + `UNIQUE(webhook_event_id)` | Bảo đảm 100 request trùng bắn đồng thời chỉ gạch nợ đúng 1 lần; fallback an toàn nếu Redis gián đoạn. |
| **Optimistic Locking (`@Version`)** | `Invoice` (`version BIGINT`), `WebhookProcessingServiceImpl` | Chống Lost Update khi 2 giao dịch hợp lệ đồng thời thanh toán vào cùng 1 hóa đơn. |
| **Transactional Inbox + DLQ Replay** | `WebhookProcessingServiceImpl`, `WebhookAdminServiceImpl` | Tách lỗi tạm thời (auto-retry 5 lần) với lỗi nghiệp vụ (`DEAD_LETTER`) và hỗ trợ Replay thủ công. |
| **Dynamic JPQL Search (`EntityManager`)** | `WebhookEventRepositoryCustomImpl` | Ghép mệnh đề `WHERE` động tận dụng Index MySQL, bind `setParameter` + whitelist `ORDER BY`. |

---

## 4. Hướng dẫn Chạy Nhanh (3 Bước)

### Yêu cầu môi trường
- **Java 21**, **Maven** (hoặc dùng Maven bundled của IntelliJ IDEA)
- **Node.js 20+ & npm**
- **Docker** (chạy Redis 7) & **MySQL 8.x** local trên cổng `3306`

### Bước 1: Khởi động Hạ tầng (Redis 7 Docker & MySQL local)
Đảm bảo MySQL 8 đang chạy ở `localhost:3306` (cấu hình tài khoản qua biến môi trường `DB_USERNAME`, `DB_PASSWORD` nếu cần), sau đó bật Redis 7:
```powershell
docker compose up -d
docker exec webhook-engine-redis redis-cli ping
# Kỳ vọng: PONG
```

### Bước 2: Chạy Kiểm thử Hồi quy (Backend + Frontend)
```powershell
# Backend (từ thư mục backend/)
mvn clean test

# Frontend (từ thư mục frontend/)
npm install
npm run check
```

### Bước 3: Khởi động Ứng dụng & Mở Các Tab Demo
```powershell
# Terminal 1 - Chạy Backend (từ backend/)
mvn spring-boot:run

# Terminal 2 - Chạy Frontend Dashboard (từ frontend/)
npm run dev
```

Mở sẵn các tab trình duyệt khi demo:
1. **React Dashboard:** `http://localhost:5173` (Tạo hóa đơn mẫu, Simulator ký HMAC/bắn trùng/sai chữ ký, theo dõi real-time & Replay `DEAD_LETTER`)
2. **Swagger UI (OpenAPI 3):** `http://localhost:8080/swagger-ui.html`
3. **JobRunr Dashboard:** `http://localhost:8000`
4. **MySQL Client (DBeaver / Workbench):** `jdbc:mysql://localhost:3306/webhook_engine`

---

## 5. Chạy Benchmark Hiệu Năng với k6

Khi Backend, MySQL 8 và Redis 7 đang chạy, chạy kịch bản **100 VUs trong 30 giây** (trộn 70% event mới + 30% event trùng lặp):

```powershell
k6 run k6/webhook-load-test.js
```

Có thể tùy biến tham số qua biến môi trường:
```powershell
k6 run -e BASE_URL=http://localhost:8080 -e K6_VUS=100 -e K6_DURATION=30s k6/webhook-load-test.js
```

---

## 6. Tài liệu Kiến trúc & Quy trình

- [AGENT_RULES.md](./AGENT_RULES.md) — Quy trình Spec-Driven 5 bước & Regression Guardrails
- [docs/SDA.md](./docs/SDA.md) — Kiến trúc tổng thể & hợp đồng JSON `ApiResponse<T>`
- [docs/API_CONTRACT.md](./docs/API_CONTRACT.md) — Single Source of Truth giữa Backend và Frontend
- [docs/PROJECT_REPORT.md](./docs/PROJECT_REPORT.md) — Báo cáo tổng kết kỹ thuật Pha 1 & Pha 2
- [docs/sdd/](./docs/sdd) — Các tài liệu đặc tả tính năng (SDD)
