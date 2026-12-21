# SDD: Dynamic Search Refactor cho Admin Webhooks (`Custom Repository + EntityManager`)

> **Trạng thái:** Approved  
> **Ngày tạo:** 2026-12-17  
> **Tính năng / Refactor:** `webhook-admin-dynamic-search`  
> **File liên quan:** [`prompts/refactor.md`](../../prompts/refactor.md), [`docs/SDA.md`](../SDA.md), [`docs/API_CONTRACT.md`](../API_CONTRACT.md), [`backend/AGENT_RULES.md`](../../backend/AGENT_RULES.md)

---

## 1. Mục tiêu & Business Rules

### 1.1. Mục tiêu
Refactor luồng truy vấn danh sách động của `GET /api/v1/admin/webhooks` từ các derived queries trong `WebhookEventRepository` (kèm `if/else` 4 nhánh ở `WebhookAdminServiceImpl`) sang pattern **Custom Repository + `EntityManager`** với JPQL động, giúp:
- Dễ dàng mở rộng bộ lọc đa tiêu chí (`status`, `provider`, `eventId`, `fromDate`, `toDate`) mà không làm bùng nổ số lượng method trong `WebhookEventRepository`.
- Tối ưu sử dụng Index của MySQL bằng cách chỉ ghép các điều kiện thực sự khác `null` / không rỗng vào mệnh đề `WHERE`.
- Tuân thủ 100% kiến trúc 3 tầng tại `backend/AGENT_RULES.md`.

### 1.2. Phạm vi (Scope)
- **In-scope:**
  - Tạo `dto/request/WebhookFilterRequest.java` (`status`, `provider`, `eventId`, `fromDate`, `toDate`).
  - Tạo `repository/WebhookEventRepositoryCustom.java` và `repository/impl/WebhookEventRepositoryCustomImpl.java`.
  - Cập nhật `WebhookEventRepository.java` kế thừa `WebhookEventRepositoryCustom` (giữ lại `findByProviderAndEventId` cho Idempotency Lớp 2; xóa 3 derived queries thừa `findByStatus`, `findByProvider`, `findByProviderAndStatus`).
  - Cập nhật `WebhookAdminService`, `WebhookAdminServiceImpl`, và `WebhookAdminController` nhận `WebhookFilterRequest`.
  - Cập nhật `docs/API_CONTRACT.md` và bổ sung bộ test cho dynamic filtering + pagination.
- **Out-of-scope:**
  - Chưa bổ sung ô tìm kiếm `eventId` / date-picker lên React UI (`DashboardPage`) — Frontend giữ tương thích ngược hoàn toàn với `status` & `provider` hiện có.

### 1.3. Business Rules & Technical Design

1. **Xây dựng JPQL động an toàn & tối ưu Index:**
   - Sử dụng `StringBuilder` + `Map<String, Object> params` để nối mệnh đề `WHERE 1=1` động:
     - `filter.getStatus() != null` -> `AND w.status = :status`
     - `filter.getProvider() != null` -> `AND w.provider = :provider`
     - `StringUtils.hasText(filter.getEventId())` -> `AND w.eventId = :eventId` *(so khớp chính xác để tận dụng B-Tree index; hoặc prefix `LIKE :eventId` nếu duyệt theo hướng đó — cần chốt ở bước review SDD)*.
     - `filter.getFromDate() != null` -> `AND w.createdAt >= :fromDate`
     - `filter.getToDate() != null` -> `AND w.createdAt <= :toDate`
   - **NGHIÊM CẤM** dùng pattern `:param IS NULL OR w.field = :param` vì gây full table scan trên MySQL.
   - Bind tham số qua `TypedQuery.setParameter(key, value)` chống SQL Injection.

2. **Validation khoảng thời gian:**
   - `fromDate` và `toDate` dùng kiểu `java.time.Instant` (chuẩn UTC ISO-8601 theo `BaseEntity.createdAt` và `docs/SDA.md`).
   - Nếu cả `fromDate` và `toDate` đều khác `null` và `fromDate.isAfter(toDate)` -> ném `BusinessException("fromDate must not be after toDate", HttpStatus.BAD_REQUEST)`.

3. **Phân trang & Sắp xếp động (Whitelist Anti-Injection):**
   - Tách riêng 2 câu JPQL dùng chung phần `WHERE`:
     - `countQuery`: `SELECT COUNT(w.id) FROM WebhookEvent w ...` -> `getSingleResult()`.
     - `dataQuery`: `SELECT w FROM WebhookEvent w ... ORDER BY ...` -> `setFirstResult((int) pageable.getOffset())`, `setMaxResults(pageable.getPageSize())`.
   - **Dynamic `ORDER BY`:** Đọc `pageable.getSort()`, chỉ cho phép các field nằm trong whitelist (`createdAt`, `updatedAt`, `status`, `provider`, `eventId`, `retryCount`, `processedAt`). Nếu không truyền hoặc không nằm trong whitelist -> fallback an toàn về `w.createdAt DESC`.
   - Nếu `total == 0L`, có thể trả sớm `new PageImpl<>(Collections.emptyList(), pageable, 0L)` mà không cần chạy `dataQuery`.

4. **Guardrails kiến trúc (`backend/AGENT_RULES.md`):**
   - `WebhookAdminController` chỉ inject `WebhookAdminService` interface.
   - `WebhookAdminServiceImpl` map `Page<WebhookEvent>` -> `PageResponse<WebhookEventResponse>` qua `WebhookEventMapper`, tuyệt đối không lộ `WebhookEvent` `@Entity` ra khỏi tầng Service.
   - **Bắt buộc giữ nguyên** `findByProviderAndEventId(PaymentProvider, String)` trong `WebhookEventRepository` để không làm gãy `WebhookIngestionServiceImpl`.

---

## 2. Database Schema

- **Không thay đổi Database Schema.**
- Truy vấn tận dụng các index hiện có trong `V1__init_schema.sql`:
  - `CONSTRAINT uk_webhook_provider_event UNIQUE (provider, event_id)`
  - `INDEX idx_webhook_status_created (status, created_at)`

---

## 3. API Contract & TypeScript Types

### 3.1. Endpoint cập nhật (Tương thích ngược 100%)

#### `GET /api/v1/admin/webhooks`
- **Mô tả:** Tra cứu Audit Log Webhook phân trang với bộ lọc động đa tiêu chí.
- **Query Parameters:**
  - Phân trang (`PageRequestDTO`): `page` (default `0`), `size` (default `10`, max `100`), `sortBy` (default `createdAt`), `sortDir` (`asc` | `desc`, default `desc`).
  - Bộ lọc (`WebhookFilterRequest`):
    - `status` (optional): `PENDING | PROCESSING | PROCESSED | DEAD_LETTER`
    - `provider` (optional): `SEPAY | PAYOS`
    - `eventId` (optional): `string`
    - `fromDate` (optional): `string` (ISO-8601 UTC, vd: `2026-12-16T00:00:00Z`)
    - `toDate` (optional): `string` (ISO-8601 UTC, vd: `2026-12-17T23:59:59Z`)
- **Response (`200 OK`):** `ApiResponse<PageResponse<WebhookEventResponse>>` (giữ nguyên cấu trúc JSON như [`docs/API_CONTRACT.md`](../API_CONTRACT.md)).
- **Mã lỗi:**
  - `400 Bad Request`: `fromDate > toDate`, `page`/`size`/`sortDir` không hợp lệ, hoặc enum `status`/`provider` sai giá trị.

### 3.2. Java DTO & TypeScript Interface

```java
// Backend: com.Minh.backend.dto.request.WebhookFilterRequest
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WebhookFilterRequest {
    private WebhookEventStatus status;
    private PaymentProvider provider;
    private String eventId;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant fromDate;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant toDate;
}
```

```typescript
// Frontend (đồng bộ vào docs/API_CONTRACT.md & webhookAdminService.ts):
export interface GetWebhooksParams extends PageRequestParams {
  status?: WebhookEventStatus;
  provider?: PaymentProvider;
  eventId?: string;
  fromDate?: string;
  toDate?: string;
}
```

---

## 4. UI Components & User Flow

- `useWebhookAudit.ts`: Bổ sung state cho `providerFilter`, `eventIdFilter`, `fromDateFilter`, `toDateFilter`, `applySearchFilters`, và `resetFilters`; chuyển đổi `datetime-local` sang UTC ISO-8601 (`toUtcIsoString`) khi gọi `webhookAdminService.getWebhooks(...)`.
- `WebhookAuditTable.tsx`: Bổ sung dropdown lọc `provider` (`ALL` / `SEPAY` / `PAYOS`), form lọc `Event ID (khớp chính xác)`, `Từ thời gian`, `Đến thời gian` cùng nút **Tìm kiếm** / **Xóa lọc** và kiểm tra `fromDate <= toDate` phía client.

---

## 5. Test Plan & Regression Scope (Gen Code -> Gen Test -> Regression Check)

### 5.1. Backend Test Cases (`backend/src/test/java/com/Minh/backend/`)
- **Repository Integration Test (`WebhookEventRepositoryCustomImplTest` hoặc tích hợp qua `WebhookAdminControllerIntegrationTest` với H2):**
  - Case 1: Không truyền filter (`WebhookFilterRequest` rỗng) -> trả toàn bộ bản ghi phân trang, đúng `totalElements`, sort `createdAt DESC`.
  - Case 2: Lọc theo `status = DEAD_LETTER` -> chỉ trả về các event `DEAD_LETTER`.
  - Case 3: Lọc kết hợp `provider = SEPAY` + `eventId = evt-target` -> chỉ trả về đúng bản ghi khớp cả 2 điều kiện.
  - Case 4: Lọc theo khoảng `fromDate`..`toDate` (`Instant`) -> chỉ trả các event trong khoảng thời gian; `fromDate > toDate` -> `400 Bad Request`.
  - Case 5: Kiểm tra phân trang (`page = 1, size = 2`) và sort động (`sortBy = eventId, sortDir = asc`).
- **Service Unit Test (`WebhookAdminServiceImplTest`):**
  - Cập nhật unit test kiểm tra `getWebhooks(filter, pageRequest)` gọi `webhookEventRepository.searchDynamic(...)`, map sang `PageResponse<WebhookEventResponse>`, và validate `fromDate > toDate`.

### 5.2. Frontend Test Cases
- Cập nhật/bổ sung test trong `webhookAdminService.test.ts` (nếu mở rộng `GetWebhooksParams` với `eventId`, `fromDate`, `toDate`).

### 5.3. Regression Impact Check
- Đảm bảo `WebhookIngestionServiceImpl` (dùng `findByProviderAndEventId`), `WebhookEngineIntegrationTest`, `WebhookResilienceIntegrationTest`, `SwaggerOpenApiIntegrationTest` không bị ảnh hưởng.
- Lệnh kiểm tra hồi quy bắt buộc:
  - Backend: `mvn test` (toàn bộ `32` tests cũ + tests mới đều PASS).
  - Frontend: `npm run check` (`tsc --noEmit` + `vitest run` + `vite build`).
