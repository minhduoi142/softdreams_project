# SDD: Redis EventId Idempotency TTL Random Jitter (Anti Cache Avalanche)

> **Trạng thái:** Approved  
> **Ngày tạo:** 2026-12-21  
> **Tính năng:** `redis-idempotency-ttl-jitter`  
> **File liên quan:** [`docs/SDA.md`](../SDA.md), [`docs/BACKEND_DEMO_GUIDE.md`](../BACKEND_DEMO_GUIDE.md), [`AGENT_RULES.md`](../../AGENT_RULES.md)

---

## 1. Mục tiêu & Business Rules

### 1.1. Mục tiêu
Ngăn ngừa hiện tượng **Cache Avalanche (Tuyết lở bộ nhớ đệm)** cho lớp Idempotency Layer 1 trên Redis (`webhook:idemp:{PROVIDER}:{eventId}`) khi hàng loạt webhook đến cùng một thời điểm (ví dụ flash sale hoặc batch payout) và bị hết hạn đồng loạt sau đúng 24 giờ.

### 1.2. Phạm vi (Scope)
- **In-scope (chỉ Backend):**
  - Bổ sung cấu hình `app.webhook.idempotency-jitter-seconds` (mặc định `3600` giây = 60 phút) vào `application.yml` (main & test) và `WebhookProperties.java`.
  - Cập nhật `WebhookIdempotencyServiceImpl.acquireLock(...)` để áp dụng **TTL + Random Jitter cộng thêm** thay vì TTL cứng `24h`.
  - Viết unit test mới `WebhookIdempotencyServiceImplTest.java` kiểm chứng dải TTL, tính phân tán jitter, trường hợp `jitter = 0` và cơ chế fallback khi Redis lỗi.
  - Cập nhật mô tả ngắn trong `docs/BACKEND_DEMO_GUIDE.md` sau khi hoàn tất.
- **Out-of-scope (Explicit Exclusion):**
  - **KHÔNG** áp dụng jitter cho `TokenRevocationServiceImpl` (`auth:blacklist:{jti}`) vì TTL của JWT blacklist bắt buộc phải bằng chính xác `expiresAt - now` để không làm suy giảm bảo mật.
  - Không thay đổi DB schema (không cần Flyway migration), không thay đổi API Contract hay Frontend.

### 1.3. Business Rules
1. **Công thức tính TTL an toàn (Additive-only Jitter):**
   $$\text{baseSeconds} = \max(1,\ \text{idempotencyTtlHours} \times 3600)$$
   $$\text{offsetSeconds} = (\text{jitterSeconds} > 0)\ ?\ \text{ThreadLocalRandom.current().nextLong}(0,\ \text{jitterSeconds} + 1)\ :\ 0$$
   $$\text{effectiveTtl} = \text{Duration.ofSeconds}(\text{baseSeconds} + \text{offsetSeconds})$$
2. **Bảo toàn SLA 24 giờ tối thiểu:**
   - Jitter **chỉ cộng thêm (`+`)**, tuyệt đối không trừ bớt (`-`), đảm bảo mọi khóa `webhook:idemp:{PROVIDER}:{eventId}` luôn tồn tại **ít nhất** đúng `idempotencyTtlHours` (24 giờ) và tối đa `24h + 1h` (với `jitter = 3600s`).
3. **Tắt jitter linh hoạt qua cấu hình:**
   - Nếu cấu hình `app.webhook.idempotency-jitter-seconds: 0` (hoặc `<= 0`), `offsetSeconds = 0`, giữ nguyên hành vi TTL cố định `baseSeconds`.
4. **Giữ nguyên hành vi Fallback & Release Lock:**
   - Khi Redis ném `DataAccessException` → log warning và trả `true` (nhường Lớp 2 MySQL `UNIQUE(provider, event_id)` chặn trùng).
   - `releaseLock(...)` tiếp tục xóa đúng key `webhook:idemp:{PROVIDER}:{eventId}` nếu bước `INSERT` DB gặp lỗi kỹ thuật.

---

## 2. Database Schema & API Contract

- **Database Schema:** Không thay đổi.
- **API Contract & Frontend:** Không thay đổi (nội bộ tầng `WebhookIdempotencyServiceImpl` và cấu hình `app.webhook`).

---

## 3. Thiết kế Chi Tiết Backend

### 3.1. Cấu hình (`application.yml` & `WebhookProperties.java`)
- `backend/src/main/resources/application.yml` & `backend/src/test/resources/application.yml`:
  ```yaml
  app:
    webhook:
      timestamp-tolerance-seconds: 300
      idempotency-ttl-hours: 24
      idempotency-jitter-seconds: 3600
  ```
- `WebhookProperties.java`:
  ```java
  private long idempotencyTtlHours = 24L;
  private long idempotencyJitterSeconds = 3600L;
  ```

### 3.2. Logic `WebhookIdempotencyServiceImpl.java`
- Tách hàm helper `Duration resolveLockTtl()` (có thể tách hàm `resolveLockTtl(long ttlHours, long jitterSeconds)` hoặc `resolveLockTtl()` gọn gàng) sử dụng `ThreadLocalRandom.current().nextLong(0, safeJitter + 1)`.
- Gọi `stringRedisTemplate.opsForValue().setIfAbsent(key, "1", ttl)` trong `acquireLock(PaymentProvider provider, String eventId)`.

---

## 4. Kế hoạch Test & Tiêu chí Nghiệm thu (Acceptance Criteria)

### 4.1. Unit Tests (`WebhookIdempotencyServiceImplTest.java`)
1. `acquireLock_usesBaseTtlPlusNonNegativeJitterWithinBounds`: Với `ttlHours = 24`, `jitterSeconds = 3600`, gọi `acquireLock` nhiều lần và verify `Duration` truyền vào `setIfAbsent` luôn nằm trong đoạn `[86400s, 90000s]`, đồng thời sinh ra ít nhất >1 giá trị khác nhau (không còn hằng số cứng).
2. `acquireLock_whenJitterIsZero_usesExactBaseTtl`: Với `ttlHours = 24`, `jitterSeconds = 0`, verify `Duration` truyền vào `setIfAbsent` bằng đúng `Duration.ofHours(24)`.
3. `acquireLock_whenRedisReturnsFalse_returnsFalseAsDuplicate`: Verify trả về `false` khi key đã tồn tại.
4. `acquireLock_whenRedisThrowsDataAccessException_fallsBackToTrue`: Verify fail-open an toàn để MySQL Layer 2 xử lý.
5. `releaseLock_deletesExpectedRedisKey`: Verify xóa đúng key `webhook:idemp:SEPAY:evt-1`.

### 4.2. Regression Check
- Chạy `mvn test` toàn bộ dự án Backend (65 test cũ + các unit test mới) đảm bảo pass 100%, `0` lỗi, `0` skipped.
