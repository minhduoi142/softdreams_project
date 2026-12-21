# Phân Tích Chi Tiết Race Conditions & Phương Án Khắc Phục

> **Phạm vi rà soát:** Toàn bộ Backend pipeline (`WebhookIngestionServiceImpl`, `WebhookProcessingServiceImpl`, `WebhookAdminServiceImpl`, `InvoiceServiceImpl`, `GlobalExceptionHandler`).  
> **Trạng thái:** Tài liệu phân tích kỹ thuật & đề xuất giải pháp (chưa áp dụng sửa code).

---

## 1. Tổng quan: Những chỗ ĐÃ an toàn vs. Chỗ CÒN rủi ro

### 1.1. Các luồng ĐÃ được bảo vệ trước Race Condition
| Kịch bản đồng thời | Cơ chế bảo vệ hiện có | Kết quả |
| :--- | :--- | :--- |
| 20+ request trùng `provider + eventId` bắn cùng 1ms vào `POST /api/v1/webhooks/{provider}` | Lớp 1 Redis `SETNX` + Lớp 2 MySQL `UNIQUE(provider, event_id)` | Chỉ 1 request `ACCEPTED`, 19 request còn lại `202 DUPLICATE_IGNORED`. |
| 2 webhook khác `eventId` cùng gạch nợ vào 1 `Invoice` cùng lúc | JPA `@Version` trên `Invoice` (`OptimisticLockingFailureException`) + JobRunr retry | Không bị Lost Update; tổng `paidAmount` luôn cộng đủ. |
| Worker chạy lại cùng 1 `webhookEventId` | `existsByWebhookEventId` + constraint `UNIQUE(webhook_event_id)` trên `payment_transactions` | Không bao giờ cộng tiền 2 lần vào sổ cái. |

### 1.2. 4 điểm VẪN CÓ THỂ xảy ra Race Condition
| # | Vị trí | Mức độ | Hậu quả |
| :--- | :--- | :--- | :--- |
| **1** | `WebhookIngestionServiceImpl` (cập nhật `jobId` vs Worker) | **Cao** | Ghi đè ngược `status` từ `PROCESSED` / `DEAD_LETTER` về `PENDING` (Lost Update). |
| **2** | `WebhookAdminServiceImpl.replayWebhook` | **Trung bình** | 2 Admin cùng bấm Replay -> đẩy 2 job thừa; Worker chạy trước khi HTTP transaction commit. |
| **3** | `WebhookIngestionServiceImpl` (`saveAndFlush` -> `jobScheduler.enqueue`) | **Trung bình (Hiếm)** | Outbox Gap: bản ghi kẹt ở `PENDING` mãi nếu `enqueue` lỗi sau khi DB đã commit. |
| **4** | `InvoiceServiceImpl.createInvoice` | **Thấp** | 2 request tạo cùng `invoiceCode` cùng lúc -> request thua bị `500` thay vì `400`. |

---

## 2. Phân tích cụ thể từng Race Condition & Cách sửa

### Race #1: Thread Ingest ghi đè ngược `status` của JobRunr Worker

- **Vị trí hiện tại:** [`WebhookIngestionServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/WebhookIngestionServiceImpl.java#L118-L127)
- **Nguyên nhân gốc:**
  1. Dòng `119`: gọi `jobScheduler.enqueue(...)` -> JobRunr đẩy job vào DB ngay lập tức.
  2. Dòng `121-126`: mở transaction mới đọc lại cả entity (`findById`), set `jobId`, rồi gọi `webhookEventRepository.save(event)` (Hibernate mặc định sinh `UPDATE webhook_events SET ..., status = ?, retry_count = ?, ... WHERE id = ?` cho **tất cả các cột**).
  3. Entity [`WebhookEvent.java`](../backend/src/main/java/com/Minh/backend/entity/WebhookEvent.java) hiện **không có `@Version`**.

#### Timeline xảy ra lỗi:
```mermaid
sequenceDiagram
    participant ING as Thread Ingest (HTTP)
    participant DB as MySQL (webhook_events)
    participant WRK as JobRunr Worker Thread

    ING->>DB: saveAndFlush(status=PENDING) [Committed]
    ING->>WRK: jobScheduler.enqueue(eventId)
    ING->>DB: TX mới: findById(id) -> đọc được status=PENDING trong RAM
    WRK->>DB: Nhặt job rất nhanh -> xử lý xong -> UPDATE status=PROCESSED [Committed]
    ING->>DB: setJobId(jobId) + save(event) -> GHI ĐÈ status=PENDING lên PROCESSED!
```

- **Hậu quả:** Trong DB, `payment_transactions` và `invoices` đã gạch nợ xong (`PAID`), nhưng `webhook_events.status` bị lật ngược thành `PENDING`. Nếu sau này có job quét `PENDING` chạy lại hoặc Admin nhìn Dashboard sẽ thấy sai trạng thái.
- **Cách khắc phục triệt để (chọn 1 trong 2 hoặc kết hợp):**
  1. **Cách A (Khuyên dùng — Update cột `jobId` cục bộ):** Viết query `@Modifying` trong `WebhookEventRepository`:
     ```java
     @Modifying
     @Query("UPDATE WebhookEvent w SET w.jobId = :jobId WHERE w.id = :id")
     int updateJobId(@Param("id") Long id, @Param("jobId") String jobId);
     ```
     Chỉ cập nhật đúng cột `job_id`, **tuyệt đối không chạm `status` hay `processed_at`**.
  2. **Cách B (Tạo `JobId` trước khi lưu `PENDING`):** Sinh sẵn `UUID jobUuid = UUID.randomUUID()`, lưu `WebhookEvent` kèm `jobId = jobUuid.toString()` ngay ở `saveAndFlush`, rồi truyền `jobUuid` vào `jobScheduler.enqueue(jobUuid, () -> ...)` — loại bỏ hoàn toàn bước `UPDATE` thứ hai.

---

### Race #2: Hai Admin cùng bấm Replay hoặc Worker chạy trước khi Transaction commit

- **Vị trí hiện tại:** [`WebhookAdminServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/WebhookAdminServiceImpl.java#L66-L91)
- **Nguyên nhân gốc (2 vấn đề đồng thời):**
  1. **Check-Then-Act trên RAM:** Kiểm tra `event.getStatus() != DEAD_LETTER` ở dòng `71` trong Java thay vì khóa ở mức DB. Hai Admin cùng bấm Replay vào `id = 15` cùng 1 mili-giây đều đọc được `status == DEAD_LETTER` -> cả 2 cùng gọi `jobScheduler.enqueue(...)`.
  2. **Enqueue trước khi Commit:** Dòng `84` gọi `jobScheduler.enqueue(...)` bên trong `@Transactional` của `replayWebhook(...)`. JobRunr dùng connection pool riêng: nếu Worker nhận job và chạy `TX1` ngay trước khi method `replayWebhook` kết thúc (`COMMIT`), Worker có thể bị block chờ row lock hoặc đọc trạng thái cũ `DEAD_LETTER` / bị `replayWebhook` ghi đè lại khi commit.

#### Timeline xảy ra lỗi:
```mermaid
sequenceDiagram
    participant A1 as Admin 1
    participant A2 as Admin 2
    participant DB as MySQL (webhook_events)
    participant JR as JobRunr Worker

    A1->>DB: findById(15) -> status=DEAD_LETTER
    A2->>DB: findById(15) -> status=DEAD_LETTER
    A1->>JR: enqueue(job-1)
    Note over A1,JR: A1 chưa commit xong status=PENDING!
    JR->>DB: Đọc event 15 (vẫn thấy DEAD_LETTER hoặc chờ lock)
    A2->>JR: enqueue(job-2) [Dư thừa]
    A1->>DB: Commit status=PENDING
    A2->>DB: Commit status=PENDING (ghi đè lên PROCESSING nếu JR đã chạy!)
```

- **Cách khắc phục triệt để:**
  1. **Atomic Conditional Update (Compare-And-Set ở DB):**
     ```java
     @Modifying
     @Query("""
         UPDATE WebhookEvent w
         SET w.status = 'PENDING', w.retryCount = 0, w.errorMessage = null, w.processedAt = null
         WHERE w.id = :id AND w.status = 'DEAD_LETTER'
         """)
     int resetDeadLetterToPending(@Param("id") Long id);
     ```
     Nếu `resetDeadLetterToPending(id) == 0`: kiểm tra `existsById(id)` -> không có thì ném `404 ResourceNotFoundException`, có nhưng không phải `DEAD_LETTER` thì ném `400 BusinessException`. Chỉ **duy nhất 1 request** thắng ở DB.
  2. **Tách `TransactionTemplate` (Commit xong mới Enqueue):** Dùng `TransactionTemplate` để commit `resetDeadLetterToPending` hoàn tất vào MySQL trước, **sau đó** mới gọi `jobScheduler.enqueue(...)` (hoặc tạo sẵn `UUID` cho `jobId` và update trong atomic query trên).

---

### Race #3: Outbox Gap giữa DB `saveAndFlush` và `jobScheduler.enqueue`

- **Vị trí hiện tại:** [`WebhookIngestionServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/WebhookIngestionServiceImpl.java#L91-L119)
- **Nguyên nhân gốc:**
  - Bước 4 commit `WebhookEvent` (`status = PENDING`) vào MySQL.
  - Bước 5 mới gọi `jobScheduler.enqueue(...)`.
  - Nếu giữa Bước 4 và Bước 5 xảy ra sự cố (App crash, mất kết nối tạm tới `jobrunr_jobs`, timeout...), DB đã lưu `PENDING` nhưng JobRunr **không có job nào được xếp hàng**. Đồng thời Redis đã giữ key `webhook:idemp:...` trong 24h nên đối tác retry cũng bị trả `DUPLICATE_IGNORED`.
- **Cách khắc phục triệt để:**
  - Bổ sung một **Recurring Sweeper Job** (chạy mỗi 1–5 phút bằng `@Recurring` của JobRunr hoặc `@Scheduled`):
    - Tìm các bản ghi có `status = PENDING` và `jobId IS NULL` đã tạo quá `60 giây` (`createdAt < now - 60s`).
    - Thực hiện `jobScheduler.enqueue(...)` bù và cập nhật `jobId` bằng atomic update `WHERE id = :id AND jobId IS NULL`.

---

### Race #4: Check-Then-Act khi tạo trùng `invoiceCode`

- **Vị trí hiện tại:** [`InvoiceServiceImpl.java`](../backend/src/main/java/com/Minh/backend/service/impl/InvoiceServiceImpl.java#L38-L57) & [`GlobalExceptionHandler.java`](../backend/src/main/java/com/Minh/backend/exception/GlobalExceptionHandler.java)
- **Nguyên nhân gốc:**
  - `existsByInvoiceCode(normalizedCode)` trả `false` cho cả 2 request đồng thời.
  - Request thứ 2 khi `save()` bị MySQL ném `DataIntegrityViolationException` (`uk_invoices_invoice_code`).
  - Vì `GlobalExceptionHandler` chưa có `@ExceptionHandler(DataIntegrityViolationException.class)`, exception này rơi xuống `handleUnexpectedException` và trả về **`500 Internal Server Error`** thay vì `400`/`409`.
- **Cách khắc phục:**
  - Bắt `DataIntegrityViolationException` ngay trong `InvoiceServiceImpl.createInvoice` (hoặc mapping tại `GlobalExceptionHandler` -> `409 Conflict` / `400 Bad Request` với thông báo `"Resource already exists or violates data integrity"`).

---

## 3. Kế hoạch Kiểm chứng (Nếu triển khai sửa)

1. **Test cho Race #1:** Chạy `WebhookIngestionServiceImpl` với `JobScheduler` chạy đồng thời ngay trong lời gọi `enqueue(...)` (mock `enqueue` chạy worker trên thread khác ngay lập tức) -> xác nhận `webhook_events.status` sau khi `ingest` kết thúc vẫn là `PROCESSED`, không bị lật ngược về `PENDING`.
2. **Test cho Race #2:** Dùng `CountDownLatch` với 5 threads cùng gọi `POST /api/v1/admin/webhooks/{id}/replay` cho cùng 1 `DEAD_LETTER` -> đúng **1 thread** trả `202 Accepted`, **4 threads** trả `400 Bad Request`, và `jobScheduler.enqueue` chỉ được gọi đúng **1 lần**.
3. **Test cho Race #4:** Dùng `CountDownLatch` với 5 threads cùng gọi `POST /api/v1/invoices` cùng 1 `invoiceCode` -> đúng **1 thread** trả `201 Created`, **4 threads** trả `400`/`409` (không có `500`).
