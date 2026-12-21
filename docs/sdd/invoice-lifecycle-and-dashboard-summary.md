# SDD: Invoice Lifecycle, Payment Ledger & Dashboard Summary (Đợt 1)

> **Trạng thái:** Approved  
> **Ngày tạo:** 2026-12-18  
> **Tính năng:** `invoice-lifecycle-and-dashboard-summary`  
> **File liên quan:** [`docs/SDA.md`](../SDA.md), [`docs/API_CONTRACT.md`](../API_CONTRACT.md), [`docs/sdd/webhook-ingestion-and-invoice-settlement.md`](./webhook-ingestion-and-invoice-settlement.md), [`AGENT_RULES.md`](../../AGENT_RULES.md)

---

## 1. Mục tiêu & Business Rules

### 1.1. Mục tiêu
Hoàn thiện trải nghiệm sản phẩm End-to-End trên Dashboard vận hành bằng cách:
1. Mở khóa dữ liệu sổ cái `payment_transactions` lên API & giao diện (Modal chi tiết từng đợt gạch nợ của một hóa đơn).
2. Cho phép **Hủy hóa đơn (`UNPAID -> CANCELLED`)** ngay trên Dashboard để dễ dàng demo luồng webhook bắn vào hóa đơn đã hủy -> `DEAD_LETTER`.
3. Hiển thị **KPI Summary Cards** ngay đầu Dashboard (tổng quan số hóa đơn, tổng tiền đã thu/trả thừa, tổng webhook `PROCESSED` vs `DEAD_LETTER`).

### 1.2. Phạm vi (Scope)
- **In-scope:**
  - Backend APIs:
    - `GET /api/v1/invoices/{id}/transactions`: Xem lịch sử các lần thanh toán của 1 hóa đơn.
    - `PATCH /api/v1/invoices/{id}/cancel`: Hủy hóa đơn đang `UNPAID`.
    - `GET /api/v1/admin/summary`: Trả số liệu KPI tổng hợp cho Dashboard.
  - Frontend UI (`DashboardPage`):
    - Khu vực KPI Cards (`DashboardSummaryCards`).
    - Cột hành động trên `InvoiceTable`: nút **Chi tiết** (mở `InvoiceTransactionsModal`) và nút **Hủy** (cho `UNPAID`).
- **Out-of-scope (để pha sau theo yêu cầu):**
  - Chưa xử lý các tối ưu Race Condition trong `RACE_CONDITION_ANALYSIS.md`.
  - Chưa thêm Spring Security / JWT login (Đợt 2).

### 1.3. Business Rules & Validation
1. **Xem lịch sử giao dịch của hóa đơn (`GET /api/v1/invoices/{id}/transactions`):**
   - Kiểm tra hóa đơn `{id}` tồn tại (`invoiceRepository.existsById(id)`). Không tồn tại -> `404 ResourceNotFoundException`.
   - Lấy danh sách `payment_transactions` theo `invoice_id`, sắp xếp mới nhất trước (`createdAt DESC`), map qua `PaymentTransactionMapper` sang `PaymentTransactionResponse` (tuyệt đối không lộ `@Entity`).
2. **Hủy hóa đơn (`PATCH /api/v1/invoices/{id}/cancel`):**
   - Tìm `Invoice` theo `{id}`. Không tồn tại -> `404 ResourceNotFoundException`.
   - **Rule trạng thái:** Chỉ cho phép hủy khi `invoice.getStatus() == InvoiceStatus.UNPAID`.
   - Nếu hóa đơn đang ở `PARTIAL`, `PAID`, hoặc đã `CANCELLED` -> ném `BusinessException("Only UNPAID invoices can be cancelled", HttpStatus.BAD_REQUEST)` (`400`).
   - Khi hợp lệ: cập nhật `status = InvoiceStatus.CANCELLED`, lưu DB và trả `InvoiceResponse`.
3. **Thống kê Dashboard (`GET /api/v1/admin/summary`):**
   - Tổng hợp trực tiếp bằng các query `COUNT` / `COALESCE(SUM(...), 0)` trong DB (không load toàn bộ bảng vào RAM):
     - Đếm số hóa đơn tổng và theo từng trạng thái (`UNPAID`, `PARTIAL`, `PAID`, `CANCELLED`).
     - Tổng tiền đã thu (`SUM(paidAmount)`) và tổng tiền trả thừa (`SUM(overpaidAmount)`), chuẩn `BigDecimal` 2 chữ số thập phân.
     - Đếm số webhook tổng, `PROCESSED`, `DEAD_LETTER`, và đang chờ/xử lý (`PENDING` + `PROCESSING`).

---

## 2. Database Schema

- **Không thay đổi Database Schema.** Toàn bộ dữ liệu được đọc/cập nhật trên 3 bảng đã có trong [`V1__init_schema.sql`](../../backend/src/main/resources/db/migration/V1__init_schema.sql) (`invoices`, `payment_transactions`, `webhook_events`).

---

## 3. API Contract & TypeScript Types

Tất cả response tuân theo wrapper `ApiResponse<T>` trong [`docs/SDA.md`](../SDA.md).

### 3.1. `GET /api/v1/invoices/{id}/transactions`
- **Mô tả:** Lấy danh sách các đợt thanh toán đã gạch nợ cho hóa đơn `{id}`.
- **Response (`200 OK`):** `ApiResponse<List<PaymentTransactionResponse>>`
```json
{
  "status": 200,
  "message": "Invoice transactions retrieved successfully",
  "data": [
    {
      "id": 10,
      "invoiceId": 1,
      "webhookEventId": 5,
      "provider": "SEPAY",
      "externalTxRef": "FT26350998877",
      "amount": 400000.00,
      "balanceAfter": 400000.00,
      "createdAt": "2026-12-18T08:00:00.000Z"
    }
  ],
  "timestamp": "2026-12-18T08:05:00.000Z",
  "errors": null
}
```
- **Mã lỗi:** `404 Not Found` nếu không tìm thấy hóa đơn `{id}`.

---

### 3.2. `PATCH /api/v1/invoices/{id}/cancel`
- **Mô tả:** Hủy một hóa đơn đang ở trạng thái `UNPAID`.
- **Response (`200 OK`):** `ApiResponse<InvoiceResponse>` (với `status: "CANCELLED"`).
- **Mã lỗi:**
  - `404 Not Found`: Không tìm thấy hóa đơn `{id}`.
  - `400 Bad Request`: Hóa đơn không ở trạng thái `UNPAID` (`PARTIAL`, `PAID`, hoặc `CANCELLED`).

---

### 3.3. `GET /api/v1/admin/summary`
- **Mô tả:** Lấy số liệu KPI tổng hợp cho Dashboard vận hành.
- **Response (`200 OK`):** `ApiResponse<DashboardSummaryResponse>`
```json
{
  "status": 200,
  "message": "Dashboard summary retrieved successfully",
  "data": {
    "totalInvoices": 12,
    "unpaidInvoices": 3,
    "partialInvoices": 2,
    "paidInvoices": 6,
    "cancelledInvoices": 1,
    "totalCollectedAmount": 8500000.00,
    "totalOverpaidAmount": 150000.00,
    "totalWebhookEvents": 18,
    "processedWebhooks": 15,
    "deadLetterWebhooks": 2,
    "pendingWebhooks": 1
  },
  "timestamp": "2026-12-18T08:05:00.000Z",
  "errors": null
}
```

---

### 3.4. Java DTOs (Backend) & TypeScript Interfaces (Frontend)

```java
// Backend: com.Minh.backend.dto.response.PaymentTransactionResponse
// Fields: Long id, Long invoiceId, Long webhookEventId, PaymentProvider provider,
//         String externalTxRef, BigDecimal amount, BigDecimal balanceAfter, Instant createdAt

// Backend: com.Minh.backend.dto.response.DashboardSummaryResponse
// Fields: long totalInvoices, long unpaidInvoices, long partialInvoices, long paidInvoices,
//         long cancelledInvoices, BigDecimal totalCollectedAmount, BigDecimal totalOverpaidAmount,
//         long totalWebhookEvents, long processedWebhooks, long deadLetterWebhooks, long pendingWebhooks
```

```typescript
// Frontend: bổ sung vào src/types/invoice.types.ts
export interface PaymentTransactionResponse {
  id: number;
  invoiceId: number;
  webhookEventId: number;
  provider: PaymentProvider;
  externalTxRef: string | null;
  amount: number;
  balanceAfter: number;
  createdAt: string;
}

// Frontend: src/types/dashboard.types.ts
export interface DashboardSummaryResponse {
  totalInvoices: number;
  unpaidInvoices: number;
  partialInvoices: number;
  paidInvoices: number;
  cancelledInvoices: number;
  totalCollectedAmount: number;
  totalOverpaidAmount: number;
  totalWebhookEvents: number;
  processedWebhooks: number;
  deadLetterWebhooks: number;
  pendingWebhooks: number;
}
```

---

## 4. UI Components & User Flow (React TypeScript)

### 4.1. Cấu trúc Files phía Frontend
- `src/types/`: cập nhật `invoice.types.ts`, thêm `dashboard.types.ts`.
- `src/services/`:
  - `invoiceService.ts`: thêm `getInvoiceTransactions(id)` và `cancelInvoice(id)`.
  - `dashboardService.ts`: thêm `getSummary()`.
- `src/hooks/`:
  - `useDashboardSummary.ts`: tải & auto-polling `3s` cho KPI cards.
  - `useInvoices.ts`: thêm `cancellingId`, `cancelError`, `cancelInvoice(id)` (tách riêng khỏi lỗi polling).
  - `useInvoiceTransactions.ts`: quản lý `selectedInvoice`, `transactions`, `loading`, `error`, `openTransactions(invoice)`, `closeTransactions()`.
- `src/components/dashboard/`:
  - `DashboardSummaryCards.tsx`: 4 KPI cards ở đầu `DashboardPage` (Hóa đơn, Doanh thu đã gạch nợ & Trả thừa, Webhook đã xử lý, `DEAD_LETTER` cần xử lý).
  - `InvoiceTable.tsx`: thêm cột **Hành động** với nút **Chi tiết** và nút **Hủy** (chỉ hiện khi `status === 'UNPAID'`).
  - `InvoiceTransactionsModal.tsx`: modal hiển thị thông tin tổng quan hóa đơn và bảng lịch sử `payment_transactions`.
- `src/pages/DashboardPage.tsx`: gắn `DashboardSummaryCards`, `InvoiceTransactionsModal`, và tự động refresh summary sau các thao tác tạo/hủy/gửi giả lập/replay.

### 4.2. Luồng người dùng (User Flow)
1. Mở Dashboard -> thấy ngay 4 **KPI Summary Cards** cập nhật mỗi 3s.
2. Tạo hóa đơn `INV-001` (`UNPAID`) -> bấm **Hủy** -> xác nhận chuyển `CANCELLED` -> thử dùng Simulator bắn tiền vào `INV-001` -> bảng Audit Log hiển thị `DEAD_LETTER` (`Cannot settle cancelled invoice`).
3. Tạo hóa đơn `INV-002` (`1,000,000`), bắn 2 lần `400,000` + `700,000` -> bấm **Chi tiết** trên dòng `INV-002` -> Modal hiện rõ 2 dòng giao dịch trong `payment_transactions` (`balanceAfter` tăng `400,000` -> `1,100,000`, `overpaidAmount = 100,000`).

---

## 5. Test Plan & Regression Scope (Gen Code -> Gen Test -> Regression Check)

### 5.1. Backend Test Cases (`backend/src/test/java/com/Minh/backend/`)
- **Unit Tests:**
  - `InvoiceServiceImplTest`: `getInvoiceTransactions` (thành công + 404), `cancelInvoice` (`UNPAID -> CANCELLED`, từ chối `PARTIAL`/`PAID`/`CANCELLED` với 400, không tìm thấy với 404).
  - `WebhookAdminServiceImplTest`: `getDashboardSummary` (trả đúng các số đếm & tổng `BigDecimal`).
- **Integration Test (`InvoiceLifecycleAndSummaryIntegrationTest`):**
  - Tạo 2 hóa đơn -> thanh toán 1 hóa đơn qua 2 webhook (`400k` + `600k`) -> gọi `GET /api/v1/invoices/{id}/transactions` kiểm tra trả đủ 2 giao dịch theo thứ tự mới nhất trước.
  - Hủy hóa đơn `UNPAID` qua `PATCH /api/v1/invoices/{id}/cancel` -> bắn webhook vào hóa đơn vừa hủy -> rơi vào `DEAD_LETTER`.
  - Thử hủy hóa đơn đã `PAID` -> trả `400 Bad Request`.
  - Gọi `GET /api/v1/admin/summary` -> kiểm tra số liệu khớp 100% với DB.

### 5.2. Frontend Test Cases (`frontend/src/**/__tests__/`)
- **Service Tests:** `invoiceService.test.ts` (thêm test `getInvoiceTransactions` & `cancelInvoice`), `dashboardService.test.ts` (`getSummary`).
- **Hook Tests:** `useInvoices.test.ts` (test `cancelInvoice` & `cancelError`), `useDashboardSummary.test.ts`.
- **Component Tests:** `DashboardSummaryCards.test.tsx`, `InvoiceTable.test.tsx` (nút Hủy chỉ hiện với `UNPAID`, nút Chi tiết gọi `onViewTransactions`), `InvoiceTransactionsModal.test.tsx`, `DashboardPage.test.tsx`.

### 5.3. Regression Impact Check
- Chạy lại toàn bộ:
  - Backend: `mvn test` (`39` tests cũ + tests mới đều PASS).
  - Frontend: `npm run check` (`tsc --noEmit` + `vitest run` + `vite build`).
