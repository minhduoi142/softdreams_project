# API Contract (Single Source of Truth)

> Tài liệu này tổng hợp toàn bộ **TypeScript Interfaces dùng chung** và **Danh sách API đã hoàn thành** ở Backend để Frontend luôn đọc trước khi implement.
> Mọi API đều tuân theo wrapper `ApiResponse<T>` được quy định trong [`docs/SDA.md`](./SDA.md).

---

## 1. Shared TypeScript Interfaces (`frontend/src/types/api.types.ts`)

```typescript
export interface ApiResponse<T> {
  status: number;
  message: string;
  data: T;
  timestamp: string;
  errors: Record<string, string> | null;
}

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

export type SortDirection = 'asc' | 'desc';

export interface PageRequestParams {
  page?: number;
  size?: number;
  sortBy?: string;
  sortDir?: SortDirection;
}
```

---

## 2. System & Health Check APIs

### 2.1. `GET /api/v1/health`
- **Mô tả:** Kiểm tra trạng thái hoạt động của Backend service và kết nối BE-FE.
- **Auth Required:** No
- **TypeScript Interface (`frontend/src/types/health.types.ts`):**

```typescript
export interface HealthCheckResponse {
  service: string;
  status: string;
  version: string;
  timestamp: string;
}
```

---

## 3. Feature APIs: Webhook Ingestion & Invoice Settlement

### 3.1. TypeScript Interfaces

#### `frontend/src/types/invoice.types.ts`
```typescript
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
  servicePackageCode?: string | null;
  servicePackageName?: string | null;
  ownerUsername?: string | null;
  totalAmount: number;
  paidAmount: number;
  overpaidAmount: number;
  status: InvoiceStatus;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface PaymentTransactionResponse {
  id: number;
  invoiceId: number;
  webhookEventId: number;
  provider: 'SEPAY' | 'PAYOS';
  externalTxRef: string | null;
  amount: number;
  balanceAfter: number;
  createdAt: string;
}
```

#### `frontend/src/types/dashboard.types.ts`
```typescript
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

#### `frontend/src/types/webhook.types.ts`
```typescript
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

#### `frontend/src/types/simulator.types.ts`
```typescript
import type { PaymentProvider, WebhookAckStatus } from './webhook.types';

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

#### `frontend/src/types/auth.types.ts`
```typescript
export interface LoginRequest {
  username: string;
  password: string;
}

export interface RegisterRequest {
  username: string;
  password: string;
  fullName: string;
}

export interface RefreshTokenRequest {
  refreshToken: string;
}

export interface LogoutRequest {
  refreshToken?: string | null;
}

export interface LoginResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresIn: number;
  refreshExpiresIn: number;
  username: string;
  fullName: string | null;
  role: string;
}

export interface UserProfileResponse {
  username: string;
  fullName: string | null;
  role: string;
}
```

#### `frontend/src/types/checkout.types.ts`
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

---

### 3.2. Endpoints

> **Lưu ý Authentication & RBAC:**
> - Public (`permitAll`): `/api/v1/auth/login`, `/api/v1/auth/register`, `/api/v1/auth/refresh`, `/api/v1/webhooks/**`, `/api/v1/health`, Swagger UI.
> - Chỉ `ROLE_ADMIN`: `/api/v1/admin/**`, `/api/v1/simulator/**`, `POST /api/v1/invoices`.
> - Đã đăng nhập (`ROLE_USER` & `ROLE_ADMIN`): `/api/v1/packages`, `/api/v1/checkout/**`, `GET /api/v1/invoices` (`ROLE_USER` chỉ thấy đơn của mình), `GET /api/v1/invoices/{id}/transactions`, `PATCH /api/v1/invoices/{id}/cancel`, `/api/v1/auth/me`, `/api/v1/auth/logout`, `/api/v1/auth/revoke-all`.

#### `POST /api/v1/auth/register`
- **Mô tả:** Đăng ký tài khoản khách hàng EasyBooks mới (luôn gán cứng `ROLE_USER`) và trả ngay cặp token đăng nhập.
- **Request:** `RegisterRequest`
- **Response (`201 Created`):** `ApiResponse<LoginResponse>`.
- **Errors:** `400 Bad Request` (validation), `409 Conflict` (trùng `username`).

#### `GET /api/v1/packages`
- **Mô tả:** Lấy danh mục 4 gói phần mềm kế toán EasyBooks chuẩn giá từ Backend.
- **Response (`200 OK`):** `ApiResponse<EasyBooksPackageResponse[]>`.

#### `POST /api/v1/checkout/orders`
- **Mô tả:** Khách hàng chọn gói EasyBooks để tạo hóa đơn thanh toán gắn với tài khoản hiện tại.
- **Request:** `CreatePackageOrderRequest`
- **Response (`201 Created`):** `ApiResponse<InvoiceResponse>`.
- **Errors:** `400 Bad Request` (`packageCode` không hợp lệ).

#### `POST /api/v1/checkout/orders/{id}/pay`
- **Mô tả:** Kích hoạt Mock Payment Gateway ký HMAC-SHA256 và bắn webhook tới `WebhookIngestionService` để gạch nợ bất đồng bộ.
- **Request:** `CheckoutPayRequest` (`provider: SEPAY | PAYOS`, `amount?`: nếu bỏ trống sẽ thanh toán đủ phần còn lại).
- **Response (`202 Accepted`):** `ApiResponse<CheckoutPayResponse>`.
- **Errors:** `400` (trạng thái đã `PAID`/`CANCELLED` hoặc `amount <= 0`), `403 Forbidden` (không phải chủ đơn), `404`.

#### `POST /api/v1/auth/login`
- **Mô tả:** Đăng nhập Dashboard (`admin` / `Admin@123` mặc định), nhận JWT Access Token ngắn hạn + Opaque Refresh Token gắn với `familyId`.
- **Request:** `LoginRequest`
- **Response (`200 OK`):** `ApiResponse<LoginResponse>`.
- **Errors:** `401 Unauthorized` (sai tài khoản/mật khẩu hoặc tài khoản bị vô hiệu hóa).

#### `POST /api/v1/auth/refresh`
- **Mô tả:** Refresh Token Rotation — thu hồi refresh token cũ và cấp cặp Access + Refresh Token mới cùng `familyId`. Nếu dùng lại refresh token đã thu hồi, hệ thống phát hiện Reuse Attack, thu hồi toàn bộ `familyId` và trả `401`.
- **Request:** `RefreshTokenRequest`
- **Response (`200 OK`):** `ApiResponse<LoginResponse>`.
- **Errors:** `401 Unauthorized` (token không hợp lệ, hết hạn, hoặc reuse detected).

#### `POST /api/v1/auth/logout`
- **Mô tả:** Đăng xuất phiên hiện tại: blacklist `jti` của Access Token trên Redis (`auth:blacklist:{jti}`) và thu hồi Refresh Token family trong MySQL.
- **Request (optional):** `LogoutRequest`
- **Response (`200 OK`):** `ApiResponse<void>`.

#### `POST /api/v1/auth/revoke-all`
- **Mô tả:** Thu hồi toàn bộ Refresh Token đang hoạt động của user hiện tại và blacklist Access Token hiện tại trên Redis.
- **Response (`200 OK`):** `ApiResponse<void>`.

#### `GET /api/v1/auth/me`
- **Mô tả:** Lấy thông tin hồ sơ tài khoản đang đăng nhập từ SecurityContext.
- **Response (`200 OK`):** `ApiResponse<UserProfileResponse>`.

#### `POST /api/v1/webhooks/{provider}`
- **Mô tả:** Tiếp nhận webhook biến động số dư (`sepay` hoặc `payos`).
- **Headers:** `X-Event-Id`, `X-Timestamp` (epoch seconds, tolerance ±300s), `X-Signature` (lowercase hex HMAC-SHA256 của `{X-Timestamp}.{rawBody}`).
- **Response (`202 Accepted`):** `ApiResponse<WebhookAckResponse>` (`ACCEPTED` hoặc `DUPLICATE_IGNORED`).
- **Errors:** `400` (provider không hỗ trợ / thiếu `X-Event-Id` / JSON rỗng hoặc lỗi), `401` (timestamp quá hạn hoặc chữ ký sai).

#### `POST /api/v1/invoices`
- **Mô tả:** Tạo hóa đơn mẫu.
- **Request:** `CreateInvoiceRequest`
- **Response (`201 Created`):** `ApiResponse<InvoiceResponse>`
- **Errors:** `400` (validation failed hoặc trùng `invoiceCode`).

#### `GET /api/v1/invoices`
- **Mô tả:** Lấy danh sách hóa đơn phân trang.
- **Query Params:** `PageRequestParams` + optional `status?: InvoiceStatus`.
- **Response (`200 OK`):** `ApiResponse<PageResponse<InvoiceResponse>>`.

#### `GET /api/v1/invoices/{id}/transactions`
- **Mô tả:** Lấy danh sách lịch sử gạch nợ (`payment_transactions`) của một hóa đơn theo thứ tự mới nhất trước.
- **Response (`200 OK`):** `ApiResponse<PaymentTransactionResponse[]>`.
- **Errors:** `404 Not Found` nếu không tìm thấy hóa đơn `{id}`.

#### `PATCH /api/v1/invoices/{id}/cancel`
- **Mô tả:** Hủy hóa đơn đang ở trạng thái `UNPAID`.
- **Response (`200 OK`):** `ApiResponse<InvoiceResponse>` (`status: "CANCELLED"`).
- **Errors:** `404 Not Found` (không tìm thấy `{id}`), `400 Bad Request` (hóa đơn không ở trạng thái `UNPAID`).

#### `GET /api/v1/admin/summary`
- **Mô tả:** Thống kê KPI tổng hợp (hóa đơn theo trạng thái, tổng tiền đã thu/trả thừa, webhook events).
- **Response (`200 OK`):** `ApiResponse<DashboardSummaryResponse>`.

#### `POST /api/v1/simulator/sign-and-send`
- **Mô tả:** Giả lập ký HMAC-SHA256 và bắn webhook (hỗ trợ cờ `invalidSignature`, `expiredTimestamp`, `sendCount` 1..5).
- **Request:** `SimulatorSendRequest`
- **Response (`200 OK`):** `ApiResponse<SimulatorSendResponse>`.

#### `GET /api/v1/admin/webhooks`
- **Mô tả:** Lấy danh sách audit log webhook phân trang bằng bộ lọc động (Custom Repository + `EntityManager`).
- **Query Params:** `PageRequestParams` (`page`, `size`, `sortBy`, `sortDir`) + optional `status?: WebhookEventStatus`, `provider?: PaymentProvider`, `eventId?: string`, `fromDate?: string` (ISO-8601 UTC), `toDate?: string` (ISO-8601 UTC).
- **Response (`200 OK`):** `ApiResponse<PageResponse<WebhookEventResponse>>`.
- **Errors:** `400 Bad Request` nếu `fromDate > toDate` hoặc tham số phân trang/enum không hợp lệ.

#### `POST /api/v1/admin/webhooks/{id}/replay`
- **Mô tả:** Kích hoạt chạy lại thủ công event đang ở trạng thái `DEAD_LETTER`.
- **Response (`202 Accepted`):** `ApiResponse<WebhookEventResponse>` (reset về `PENDING`, `retryCount = 0`).
- **Errors:** `404` (không tìm thấy `id`), `400` (event không ở trạng thái `DEAD_LETTER`).

---

## 4. OpenAPI & Swagger UI Endpoints (Backend Docs)

- `GET /swagger-ui.html` — Redirects (`302`) tới `/swagger-ui/index.html` (Swagger UI tương tác).
- `GET /swagger-ui/index.html` — Giao diện Swagger UI (`200 OK`).
- `GET /v3/api-docs` — OpenAPI 3 JSON specification (`200 OK`).
