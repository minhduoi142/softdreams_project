# SDD: EasyBooks Customer Portal, Registration, Mock Webhook Checkout & RBAC (Đợt 3)

> **Trạng thái:** Approved  
> **Ngày tạo:** 2026-12-18  
> **Tính năng:** `easybooks-user-checkout-rbac`  
> **File liên quan:** [`docs/SDA.md`](../SDA.md), [`docs/API_CONTRACT.md`](../API_CONTRACT.md), [`docs/sdd/dashboard-jwt-authentication.md`](./dashboard-jwt-authentication.md), [`AGENT_RULES.md`](../../AGENT_RULES.md)

---

## 1. Mục tiêu & Business Rules

### 1.1. Mục tiêu
Biến dự án thành một **bài toán hoàn chỉnh đầu-cuối (End-to-End SaaS Billing + Webhook Settlement)** lấy ngữ cảnh mua các gói phần mềm kế toán **EasyBooks (Softdreams)**:
1. Bổ sung **màn hình & API Đăng ký tài khoản mới (`ROLE_USER`)** cùng tài khoản demo `user` / `User@123`.
2. Phân quyền **RBAC rõ ràng (`ROLE_USER` vs `ROLE_ADMIN`)** ở cả Backend (`403 Forbidden`) lẫn Frontend (Customer Portal vs Admin Operations Dashboard).
3. Cho phép khách hàng chọn gói **EasyBooks** → tạo hóa đơn `UNPAID` → bấm **Thanh toán qua Mock Gateway (SePay / PayOS)** → hệ thống tự ký **HMAC-SHA256** và bắn **Webhook** qua đúng pipeline `WebhookIngestionService` để gạch nợ tự động.

### 1.2. Phạm vi (Scope)
- **In-scope:**
  - **Backend:**
    - Flyway `V3__add_invoice_owner_and_package.sql`: bổ sung `user_id` (FK -> `users.id`), `service_package_code`, `service_package_name` vào bảng `invoices`.
    - `POST /api/v1/auth/register` (`permitAll`): đăng ký tài khoản mới (luôn gán `ROLE_USER`), trả `LoginResponse` (`201 Created`).
    - `AdminDataInitializer`: seed thêm tài khoản demo `user` / `User@123` (`ROLE_USER`) bên cạnh `admin` / `Admin@123` (`ROLE_ADMIN`).
    - Danh mục gói dịch vụ cố định `EasyBooksPackage` (enum, không cần bảng `products` phức tạp) + `GET /api/v1/packages`.
    - `CheckoutController` & `CheckoutService` / `CheckoutServiceImpl`:
      - `POST /api/v1/checkout/orders` (chọn gói EasyBooks → tạo hóa đơn gắn với user hiện tại).
      - `POST /api/v1/checkout/orders/{id}/pay` (Mock Gateway ký HMAC-SHA256 + gọi `WebhookIngestionService.ingest(...)` để xử lý thanh toán bất đồng bộ).
    - Cập nhật `InvoiceServiceImpl` & `InvoiceRepository`:
      - Chống **IDOR**: `ROLE_USER` chỉ xem, xem transactions, hủy và thanh toán được hóa đơn thuộc `user_id` của chính mình (`403 Forbidden` nếu đụng hóa đơn người khác); `ROLE_ADMIN` xem và thao tác được toàn bộ.
    - Cập nhật `SecurityConfig`: khóa `/api/v1/admin/**` và `/api/v1/simulator/**` chỉ cho `ROLE_ADMIN` (nếu `ROLE_USER` gọi trả `403 Forbidden` qua `RestAccessDeniedHandler`).
  - **Frontend:**
    - Màn hình chuyển đổi **Đăng nhập / Đăng ký** (`LoginPage.tsx` + `RegisterForm` hoặc `AuthPage`), giữ Single-Flight Refresh Token trên `axiosClient.ts`.
    - Giao diện mới **`CustomerPortalPage.tsx`** dành riêng cho `ROLE_USER`:
      - Khu vực chọn mua 4 gói **EasyBooks** (chỉ 1 click để tạo hóa đơn).
      - Khu vực **Hóa đơn EasyBooks của tôi**: hiển thị gói dịch vụ, tiến độ thanh toán (`paidAmount / totalAmount`), nút **Thanh toán SePay / PayOS** (cho phép chọn thanh toán đủ hoặc trả trước một phần để thử `PARTIAL`), nút **Xem giao dịch**, nút **Hủy** (khi `UNPAID`), và tự động làm mới trạng thái sau khi bắn webhook.
    - `App.tsx` điều hướng theo `user.role`: `ROLE_ADMIN` → `DashboardPage`, `ROLE_USER` → `CustomerPortalPage`.
- **Out-of-scope:**
  - Chưa làm giỏ hàng nhiều sản phẩm, quản lý kho, xuất PDF hóa đơn điện tử, hay sửa 4 Race Conditions trong `docs/RACE_CONDITION_ANALYSIS.md`.

### 1.3. Business Rules chi tiết
1. **Bảo mật Đăng ký (`POST /api/v1/auth/register`):**
   - Request chỉ nhận `username`, `password`, `fullName`. Không nhận `role` từ client; Backend luôn gán cứng `ROLE_USER` để chống leo thang đặc quyền (Privilege Escalation).
   - `username` không phân biệt khoảng trắng đầu/cuối (`trim()`). Nếu đã tồn tại → trả `409 Conflict` (`ApiResponse.error(409, "Username already exists: ...")`).
   - Đăng ký thành công → lưu `users`, tạo luôn cặp Access + Refresh Token (`familyId` mới) và trả `201 Created` (`LoginResponse`) để user vào thẳng Customer Portal.
2. **Danh mục gói EasyBooks (Single Source of Truth tại Backend):**
   | `code` | `name` | `billingCycle` | `price` (VND) | Mô tả ngắn |
   |---|---|---|---:|---|
   | `EASYBOOKS_HKD` | EasyBooks Hộ Kinh Doanh | 1 năm | `500000.00` | Phù hợp hộ kinh doanh cá thể theo Thông tư 88 |
   | `EASYBOOKS_STARTER` | EasyBooks Doanh Nghiệp Starter | 1 năm | `1500000.00` | Tối đa 300 chứng từ/năm, 2 người dùng |
   | `EASYBOOKS_PRO` | EasyBooks Doanh Nghiệp Pro | 1 năm | `3000000.00` | Tối đa 3.000 chứng từ/năm, tích hợp hóa đơn điện tử |
   | `EASYBOOKS_ENTERPRISE` | EasyBooks Enterprise | 1 năm | `6000000.00` | Không giới hạn chứng từ, đa chi nhánh & API |
   - Khi tạo đơn qua `POST /api/v1/checkout/orders`, Backend lấy `totalAmount` trực tiếp từ `EasyBooksPackage` (không tin giá gửi từ Frontend).
3. **Chống IDOR & Phân quyền sở hữu Hóa đơn:**
   - `Invoice.user` (`user_id`) lưu chủ sở hữu hóa đơn (`NULL` cho các hóa đơn mẫu tạo trực tiếp trước đây hoặc qua API Admin/k6).
   - `GET /api/v1/invoices`:
     - `ROLE_ADMIN`: truy vấn tất cả hóa đơn (như cũ).
     - `ROLE_USER`: chỉ truy vấn hóa đơn có `user.id == currentUser.id`.
   - `GET /api/v1/invoices/{id}/transactions`, `PATCH /api/v1/invoices/{id}/cancel`, `POST /api/v1/checkout/orders/{id}/pay`:
     - Nếu người gọi có `ROLE_USER` và `invoice.getUser() == null || !invoice.getUser().getId().equals(currentUser.getId())` → ném `BusinessException(..., HttpStatus.FORBIDDEN)`.
4. **Cơ chế Mock Payment Gateway (`POST /api/v1/checkout/orders/{id}/pay`):**
   - Không cộng tiền trực tiếp vào bảng `invoices`!
   - Validate hóa đơn không ở trạng thái `CANCELLED` hoặc `PAID` (`400 Bad Request` nếu vi phạm).
   - Tính số tiền thanh toán: nếu client không truyền `amount` → mặc định `remainingAmount = totalAmount.subtract(paidAmount)`. Nếu có truyền `amount` → phải `> 0`.
   - Đóng vai trò cổng thanh toán bên thứ 3: sinh `eventId = "evt_eb_" + UUID`, `timestamp = epochSeconds`, `rawBody = JSON({ invoiceCode, amount, transactionRef })`, ký `signature = HmacSignatureUtil.computeSignatureHex(...)` bằng secret của `provider` (`SEPAY` hoặc `PAYOS`), rồi gọi **`webhookIngestionService.ingest(provider, eventId, timestamp, signature, rawBody)`**.
   - **Lý do chọn gọi `webhookIngestionService.ingest(...)` thay vì tách microservice hay loopback `RestTemplate`:**
     - Vẫn đi qua **100% đường ống Webhook thật**: verify HMAC-SHA256 & timestamp ±300s → Redis Idempotency Lock → lưu `webhook_events` (`PENDING`) → đẩy JobRunr Worker gạch nợ `invoices` & ghi `payment_transactions`.
     - Không làm tăng container Docker, không phụ thuộc port động khi chạy `@SpringBootTest` (`MockMvc`), và không gây nghẽn thread Tomcat tự gọi chính mình.

---

## 2. Database Schema (`V3__add_invoice_owner_and_package.sql`)

```sql
-- V3__add_invoice_owner_and_package.sql
ALTER TABLE invoices
    ADD COLUMN user_id              BIGINT       NULL AFTER customer_name,
    ADD COLUMN service_package_code VARCHAR(64)  NULL AFTER user_id,
    ADD COLUMN service_package_name VARCHAR(150) NULL AFTER service_package_code,
    ADD CONSTRAINT fk_invoices_user FOREIGN KEY (user_id) REFERENCES users (id),
    ADD INDEX idx_invoices_user_id (user_id);
```

- Các hóa đơn cũ hoặc tạo từ k6 / Admin `POST /api/v1/invoices` giữ `user_id = NULL`, `service_package_code = NULL` (tương thích ngược 100%).

---

## 3. API Contract & TypeScript Types

### 3.1. Shared Types (`frontend/src/types/`)

#### Bổ sung vào `frontend/src/types/auth.types.ts`
```typescript
export interface RegisterRequest {
  username: string;
  password: string;
  fullName: string;
}
```

#### Bổ sung vào `frontend/src/types/invoice.types.ts`
```typescript
export interface InvoiceResponse {
  id: number;
  invoiceCode: string;
  customerName: string;
  servicePackageCode: string | null;
  servicePackageName: string | null;
  ownerUsername: string | null;
  totalAmount: number;
  paidAmount: number;
  overpaidAmount: number;
  status: InvoiceStatus;
  version: number;
  createdAt: string;
  updatedAt: string;
}
```

#### Mới: `frontend/src/types/checkout.types.ts`
```typescript
import type { PaymentProvider, WebhookAckStatus } from './webhook.types';

export interface EasyBooksPackageResponse {
  code: string;
  name: string;
  billingCycle: string;
  price: number;
  description: string;
}

export interface CreatePackageOrderRequest {
  packageCode: string;
  customerName?: string;
}

export interface CheckoutPayRequest {
  provider: PaymentProvider;
  amount?: number;
}

export interface CheckoutPayResponse {
  invoiceCode: string;
  provider: PaymentProvider;
  eventId: string;
  amount: number;
  transactionRef: string;
  ackStatus: WebhookAckStatus;
  message: string;
}
```

### 3.2. Endpoints mới & cập nhật phân quyền

| Method & Path | Quyền | Request | Response (`ApiResponse<T>`) | Mã lỗi |
|---|---|---|---|---|
| `POST /api/v1/auth/register` | `permitAll` | `RegisterRequest` | `201 Created`: `LoginResponse` | `400` validation, `409` trùng username |
| `GET /api/v1/packages` | `authenticated` | - | `200 OK`: `EasyBooksPackageResponse[]` | `401` |
| `POST /api/v1/checkout/orders` | `authenticated` | `CreatePackageOrderRequest` | `201 Created`: `InvoiceResponse` | `400` mã gói không hợp lệ, `401` |
| `POST /api/v1/checkout/orders/{id}/pay` | `authenticated` (owner or ADMIN) | `CheckoutPayRequest` | `202 Accepted`: `CheckoutPayResponse` | `400` trạng thái/số tiền sai, `403` không phải chủ đơn, `404` |
| `GET /api/v1/invoices` | `authenticated` | `status`, `PageRequestParams` | `200 OK`: `PageResponse<InvoiceResponse>` (USER chỉ thấy đơn của mình) | `401` |
| `GET /api/v1/admin/**` & `POST /api/v1/simulator/**` | `hasRole("ADMIN")` | *(giữ nguyên)* | *(giữ nguyên)* | `401`, `403` nếu là `ROLE_USER` |

---

## 4. Kiến trúc Backend & Frontend

### 4.1. Backend Layers (tuân thủ `backend/AGENT_RULES.md`)
- **Entity & Enum:**
  - `EasyBooksPackage.java` (`entity/enums`): định nghĩa 4 gói EasyBooks (`code`, `displayName`, `billingCycle`, `price`, `description`) + helper `fromCode(String)`.
  - `Invoice.java`: thêm `@ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "user_id") private User user;`, `servicePackageCode`, `servicePackageName`.
- **Mapper:**
  - `InvoiceMapper.java`: map thêm `servicePackageCode`, `servicePackageName`, và `ownerUsername` (`invoice.getUser() != null ? invoice.getUser().getUsername() : null`).
- **Repository:**
  - `InvoiceRepository.java`: thêm `Page<Invoice> findByUserId(Long userId, Pageable pageable)` và `Page<Invoice> findByUserIdAndStatus(Long userId, InvoiceStatus status, Pageable pageable)`.
- **Service & Controller:**
  - `AuthService` / `AuthServiceImpl` & `AuthController`: thêm `register(RegisterRequest)`.
  - `CheckoutService` / `CheckoutServiceImpl` & `CheckoutController`: xử lý `getPackages()`, `createPackageOrder(username, request)`, `payOrder(username, isAdmin, invoiceId, request)`.
  - `InvoiceService` / `InvoiceServiceImpl` & `InvoiceController`: nhận context `Authentication` để phân tách truy vấn `ROLE_USER` vs `ROLE_ADMIN` và kiểm tra quyền sở hữu khi `cancelInvoice` / `getInvoiceTransactions`.
- **SecurityConfig:**
  - `.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/refresh").permitAll()`
  - `.requestMatchers("/api/v1/admin/**", "/api/v1/simulator/**").hasRole("ADMIN")`

### 4.2. Frontend Layers (tuân thủ `frontend/AGENT_RULES.md`)
- **Types:** `auth.types.ts`, `invoice.types.ts`, `checkout.types.ts`.
- **Services:**
  - `authService.ts`: thêm `register(payload)`.
  - `checkoutService.ts`: `getPackages()`, `createOrder(payload)`, `payOrder(invoiceId, payload)`.
- **Hooks:**
  - `useAuth.ts`: thêm `register(payload)`.
  - `useCustomerCheckout.ts`: nạp `packages` + danh sách `invoices` của user, xử lý `createOrder`, `payOrder` (kèm polling ngắn làm mới sau 800ms để UI tự chuyển `UNPAID` -> `PAID`), `cancelOrder`.
- **Components & Pages:**
  - `LoginPage.tsx`: hỗ trợ tab **Đăng nhập** / **Đăng ký tài khoản** + gợi ý 2 tài khoản demo `admin` (`ROLE_ADMIN`) và `user` (`ROLE_USER`).
  - `CustomerPortalPage.tsx` (dành cho `ROLE_USER`):
    - Danh sách card 4 gói **EasyBooks** (hiển thị giá, chu kỳ, mô tả, nút **Mua gói ngay**).
    - Bảng **Hóa đơn của tôi**: cột Mã đơn, Gói EasyBooks, Số tiền / Đã thanh toán, Trạng thái, Thao tác (**Thanh toán qua SePay/PayOS**, **Chi tiết giao dịch**, **Hủy đơn**).
    - Modal nhỏ khi bấm **Thanh toán**: chọn cổng `SEPAY` / `PAYOS` và chọn trả đủ phần còn lại hoặc nhập số tiền trả trước 1 phần.
  - `App.tsx`: render `CustomerPortalPage` nếu `user.role === 'ROLE_USER'`, render `DashboardPage` nếu `user.role === 'ROLE_ADMIN'`.

---

## 5. Kế hoạch Test & Tiêu chí Nghiệm thu (Acceptance Criteria)

### 5.1. Backend Tests
- `AuthServiceImplTest`: test `register` thành công (`ROLE_USER`) và trùng username ném `409 Conflict`.
- `CheckoutServiceImplTest`: test tạo đơn EasyBooks lấy đúng giá gói, test `payOrder` ký HMAC & gọi `webhookIngestionService.ingest(...)`, test `payOrder` hóa đơn đã `PAID`/`CANCELLED` ném `400`, test `payOrder` đơn của user khác ném `403`.
- `AuthAndSecurityIntegrationTest` / `EasyBooksCheckoutIntegrationTest`:
  - `POST /api/v1/auth/register` -> `201 Created` trả token `ROLE_USER`.
  - User A (`ROLE_USER`) tạo đơn EasyBooks -> `201 UNPAID` -> bấm pay `SEPAY` -> `202 ACCEPTED` -> Worker xử lý chuyển hóa đơn sang `PAID` & tạo `payment_transactions`!
  - User A gọi `/api/v1/admin/webhooks` hoặc `/api/v1/simulator/sign-and-send` -> `403 Forbidden`.
  - User B cố xem transactions / cancel / pay hóa đơn của User A -> `403 Forbidden`.
  - Toàn bộ `mvn test` cũ (57 tests) vẫn pass 100%.

### 5.2. Frontend Tests (`npm run check`)
- `authService.test.ts` & `useAuth.test.ts`: test `register`.
- `checkoutService.test.ts` & `useCustomerCheckout.test.ts`: test load gói EasyBooks, tạo đơn, bắn mock checkout pay.
- `LoginPage.test.tsx`: test chuyển sang tab Đăng ký và submit form đăng ký.
- `CustomerPortalPage.test.tsx` & `App.test.tsx`: test `ROLE_USER` render `CustomerPortalPage` (mua gói + thanh toán), `ROLE_ADMIN` render `DashboardPage`.
- Kiểm tra `tsc --noEmit`, `vitest run`, `vite build` và `k6 inspect k6/webhook-load-test.js` pass 100%.
