# SDD: Dashboard JWT Authentication, Refresh Token Rotation & Revocation (Đợt 2)

> **Trạng thái:** Approved  
> **Ngày tạo:** 2026-12-18  
> **Tính năng:** `dashboard-jwt-authentication`  
> **File liên quan:** [`docs/SDA.md`](../SDA.md), [`docs/API_CONTRACT.md`](../API_CONTRACT.md), [`AGENT_RULES.md`](../../AGENT_RULES.md)

---

## 1. Mục tiêu & Business Rules

### 1.1. Mục tiêu
Hoàn thiện lớp bảo mật người dùng cho Dashboard & Admin APIs bằng **Spring Security + Short-lived JWT Access Token + Refresh Token Rotation + Instant Token Revocation** (tận dụng hạ tầng MySQL 8 + Redis 7 đã có), đồng thời giữ nguyên cơ chế **HMAC-SHA256** cho Webhook Server-to-Server.

### 1.2. Phạm vi (Scope)
- **In-scope:**
  - Backend:
    - Flyway migration `V2__add_users.sql`: tạo bảng `users` + bảng `refresh_tokens` (lưu SHA-256 hash, `family_id`, `revoked`, `replaced_by_token_id`) + `AdminDataInitializer` seed tài khoản `admin` / `Admin@123` (`BCrypt`).
    - Thêm `spring-boot-starter-security`, `jjwt` (`0.12.6`), `spring-security-test`.
    - `JwtService` / `JwtServiceImpl`: sinh & verify Access Token (`HS256`, có `jti` UUID, TTL ngắn `900s` = 15 phút).
    - `TokenRevocationService` / `TokenRevocationServiceImpl`: thu hồi Access Token tức thì bằng **Redis Blacklist** (`auth:blacklist:{jti}` với TTL = thời gian sống còn lại của token).
    - `AuthService` / `AuthServiceImpl` & `AuthController`:
      - `POST /api/v1/auth/login` (cấp cặp `accessToken` + `refreshToken`)
      - `POST /api/v1/auth/refresh` (xoay vòng token — **Refresh Token Rotation** + **Reuse Detection**)
      - `POST /api/v1/auth/logout` (thu hồi cả `refreshToken` family trong DB lẫn `jti` Access Token trong Redis)
      - `POST /api/v1/auth/revoke-all` (thu hồi toàn bộ phiên đăng nhập của user hiện tại)
      - `GET /api/v1/auth/me` (lấy thông tin user từ JWT hợp lệ)
    - `SecurityConfig`, `JwtAuthenticationFilter` (check chữ ký JWT + check Redis blacklist), `RestAuthenticationEntryPoint` (`401`), `RestAccessDeniedHandler` (`403`), và `OpenApiConfig` (Swagger Authorize Bearer).
  - Frontend:
    - `auth.types.ts`, `authService.ts`, `useAuth.ts`, `LoginPage.tsx`.
    - Nâng cấp `axiosClient.ts` với **Single-Flight Refresh Queue (`refreshPromise`)**: khi nhiều API polling cùng gặp `401`, chỉ gọi `/auth/refresh` đúng 1 lần để lấy cặp token mới rồi retry các request đang chờ (tránh kích hoạt nhầm Reuse Detection).
    - Cập nhật `App.tsx` & `DashboardPage.tsx` (hiển thị user + nút **Đăng xuất** gọi `/auth/logout`).
  - Benchmark:
    - Cập nhật `k6/webhook-load-test.js` (`setup()` login lấy JWT trước khi tạo hóa đơn mẫu).
- **Out-of-scope:**
  - Chưa làm đăng ký user công khai, quên mật khẩu, hay xử lý Race Condition trong `RACE_CONDITION_ANALYSIS.md`.

### 1.3. Business Rules & Security Mechanics

1. **Whitelist Public Endpoints (`permitAll`):**
   - `POST /api/v1/auth/login`, `POST /api/v1/auth/refresh`
   - `POST /api/v1/webhooks/{provider}` (xác thực bằng **HMAC-SHA256 + `±300s`**)
   - `GET /api/v1/health`, `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs/**`, `OPTIONS /**`
2. **Protected Endpoints:**
   - `/api/v1/invoices/**`, `/api/v1/admin/**`, `/api/v1/simulator/**`, `/api/v1/auth/me`, `/api/v1/auth/logout`, `/api/v1/auth/revoke-all` -> yêu cầu JWT Access Token hợp lệ và **chưa bị revoke** trong Redis.
3. **Refresh Token Rotation & Reuse Detection:**
   - Khi `POST /api/v1/auth/login` thành công: tạo `familyId` (UUID mới), sinh `refreshToken` thô ngẫu nhiên (`SecureRandom`), lưu **SHA-256 hex (`token_hash`)** vào `refresh_tokens` (TTL 7 ngày = `604800s`).
   - Khi gọi `POST /api/v1/auth/refresh` với `refreshToken`:
     - Hash SHA-256 -> tìm trong `refresh_tokens`. Không thấy hoặc `expires_at <= now` -> trả `401 Unauthorized`.
     - **Phát hiện tái sử dụng (Token Reuse Detection):** Nếu bản ghi đã có `revoked == true` -> nghi ngờ token bị đánh cắp và dùng lại -> **thu hồi toàn bộ `family_id` đó** (`UPDATE refresh_tokens SET revoked = true WHERE family_id = :familyId`) -> trả `401 Unauthorized`.
     - Nếu hợp lệ (`revoked == false`, chưa hết hạn): đánh dấu token cũ `revoked = true`, tạo `refreshToken` mới cùng `family_id`, ghi `replaced_by_token_id`, cấp `accessToken` + `refreshToken` mới (`200 OK`).
4. **Revoke Token (Thu hồi tức thì):**
   - **Logout (`POST /api/v1/auth/logout`):**
     - Đánh dấu `revoked = true` cho `refreshToken` (hoặc toàn bộ `family_id` của nó) trong MySQL.
     - Đọc `jti` và `exp` từ `Authorization: Bearer <accessToken>`, lưu vào Redis key `auth:blacklist:{jti}` với `TTL = max(1s, exp - now)`.
     - Các request sau dùng lại đúng `accessToken` đó sẽ bị `JwtAuthenticationFilter` chặn với `401 Unauthorized`.
   - **Revoke All (`POST /api/v1/auth/revoke-all`):**
     - Thu hồi toàn bộ `refresh_tokens` của user trong MySQL và blacklist `jti` Access Token hiện tại vào Redis.
   - *(Fallback Redis: nếu Redis tạm gián đoạn khi kiểm tra blacklist, log cảnh báo và vẫn cho qua kiểm tra chữ ký JWT hoặc cấu hình fail-open có log để không làm sập Dashboard).*

---

## 2. Database Schema (`V2__add_users.sql` — MySQL 8.x)

```sql
-- V2__add_users.sql
CREATE TABLE users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(64)  NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name     VARCHAR(120) NOT NULL,
    role          VARCHAR(32)  NOT NULL DEFAULT 'ROLE_ADMIN',
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    DATETIME(6)  NOT NULL,
    updated_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_username UNIQUE (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE refresh_tokens (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    user_id              BIGINT       NOT NULL,
    token_hash           VARCHAR(64)  NOT NULL,
    family_id            VARCHAR(64)  NOT NULL,
    expires_at           DATETIME(6)  NOT NULL,
    revoked              BOOLEAN      NOT NULL DEFAULT FALSE,
    replaced_by_token_id BIGINT       NULL,
    created_at           DATETIME(6)  NOT NULL,
    updated_at           DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_user FOREIGN KEY (user_id) REFERENCES users (id),
    INDEX idx_refresh_family (family_id),
    INDEX idx_refresh_user_revoked (user_id, revoked)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

---

## 3. API Contract & TypeScript Types

### 3.1. `POST /api/v1/auth/login`
- **Auth Required:** No
- **Request (`LoginRequest`):** `{ "username": "admin", "password": "Admin@123" }`
- **Response (`200 OK`):** `ApiResponse<LoginResponse>`
```json
{
  "status": 200,
  "message": "Login successful",
  "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "refreshToken": "rt_9f8a7b...",
    "tokenType": "Bearer",
    "expiresIn": 900,
    "refreshExpiresIn": 604800,
    "username": "admin",
    "fullName": "System Administrator",
    "role": "ROLE_ADMIN"
  },
  "timestamp": "2026-12-18T08:21:41.000Z",
  "errors": null
}
```

### 3.2. `POST /api/v1/auth/refresh`
- **Auth Required:** No
- **Request (`RefreshTokenRequest`):** `{ "refreshToken": "rt_9f8a7b..." }`
- **Response (`200 OK`):** `ApiResponse<LoginResponse>` (cặp `accessToken` + `refreshToken` mới sau rotation).
- **Errors:** `401 Unauthorized` nếu token không tồn tại, hết hạn, hoặc đã bị revoke (kèm thu hồi toàn bộ `family_id` nếu phát hiện reuse).

### 3.3. `POST /api/v1/auth/logout`
- **Auth Required:** Yes (`Authorization: Bearer <accessToken>`)
- **Request (`LogoutRequest`):** `{ "refreshToken": "rt_9f8a7b..." }` (`refreshToken` optional nếu chỉ muốn blacklist Access Token).
- **Response (`200 OK`):** `ApiResponse<Void>` (`message: "Logged out successfully"`).

### 3.4. `POST /api/v1/auth/revoke-all`
- **Auth Required:** Yes (`Authorization: Bearer <accessToken>`)
- **Response (`200 OK`):** `ApiResponse<Void>` (`message: "All active sessions revoked"`).

### 3.5. `GET /api/v1/auth/me`
- **Auth Required:** Yes (`Authorization: Bearer <accessToken>`)
- **Response (`200 OK`):** `ApiResponse<UserProfileResponse>` (`username`, `fullName`, `role`).

### 3.6. TypeScript Interfaces (`frontend/src/types/auth.types.ts`)
```typescript
export interface LoginRequest {
  username: string;
  password: string;
}

export interface RefreshTokenRequest {
  refreshToken: string;
}

export interface LogoutRequest {
  refreshToken?: string;
}

export interface LoginResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresIn: number;
  refreshExpiresIn: number;
  username: string;
  fullName: string;
  role: string;
}

export interface UserProfileResponse {
  username: string;
  fullName: string;
  role: string;
}
```

---

## 4. UI Components & User Flow (React TypeScript)

- **`src/services/authService.ts`:** Lưu/đọc/xóa `access_token` và `refresh_token`, gọi `/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/revoke-all`, `/auth/me`.
- **`src/services/axiosClient.ts`:**
  - Request Interceptor gắn `Authorization: Bearer <access_token>`.
  - Response Interceptor khi nhận `401` (ngoại trừ `/auth/login`, `/auth/refresh`, `/auth/logout`):
    - Dùng biến `refreshPromise` (Single-Flight) gọi `/auth/refresh` tối đa 1 lần cho các request bị `401` đồng thời.
    - Cập nhật `access_token` & `refresh_token` mới -> tự động retry request gốc với token mới.
    - Nếu refresh lỗi -> xóa sạch tokens và phát event `auth:unauthorized` về `useAuth`.
- **`src/hooks/useAuth.ts`**, **`src/pages/LoginPage.tsx`**, **`src/pages/DashboardPage.tsx`**, **`src/App.tsx`**:
  - Hỗ trợ đăng nhập, tự khôi phục phiên qua `getMe()` (nếu access token hết hạn nhưng refresh token còn hạn -> `axiosClient` tự rotate âm thầm!), nút **Đăng xuất** (revoke token hiện tại) và **Đăng xuất tất cả thiết bị** (`revokeAll`).

---

## 5. Test Plan & Regression Scope (Gen Code -> Gen Test -> Regression Check)

### 5.1. Backend Test Cases
- **Unit Tests:**
  - `JwtServiceImplTest`: Sinh token có `jti`, parse claims, verify expiration/invalid signature.
  - `AuthServiceImplTest`: Login cấp cặp token; Refresh xoay vòng thu hồi token cũ & cấp token mới; Refresh với token đã revoke -> thu hồi cả `family_id` và ném `401`; Logout blacklist `jti` vào Redis & revoke refresh token; Revoke-all thu hồi mọi token của user.
- **Integration Tests (`AuthAndSecurityIntegrationTest`):**
  - Protected endpoints không có JWT -> `401` chuẩn `ApiResponse`.
  - Login -> dùng `accessToken` gọi `/invoices`, `/admin/summary` -> `200 OK`.
  - Refresh rotation: gọi `/auth/refresh` lần 1 -> `200` (cấp token mới); dùng lại `refreshToken` cũ lần 2 (Reuse Attack) -> `401` và `refreshToken` mới của cùng family cũng bị vô hiệu (`401`)!
  - Logout -> dùng lại `accessToken` cũ (vẫn còn hạn `exp`) gọi `/invoices` -> bị chặn `401` nhờ Redis blacklist!
  - `POST /api/v1/webhooks/sepay` **không cần JWT**, vẫn hoạt động bình thường với HMAC (`202 Accepted`).

### 5.2. Frontend Test Cases
- `axiosClient.test.ts`: thêm test **Single-Flight Refresh** khi 2 request song song cùng nhận `401` -> `/auth/refresh` chỉ gọi 1 lần và cả 2 request đều retry thành công với token mới; refresh fail -> clear tokens & dispatch `auth:unauthorized`.
- `authService.test.ts`, `useAuth.test.ts`, `LoginPage.test.tsx`, cập nhật `App.test.tsx` & `DashboardPage.test.tsx`.

### 5.3. Regression Impact Check
- Backend: `mvn test` (`44` tests cũ + tests mới đều PASS).
- Frontend: `npm run check` (`tsc --noEmit` + `vitest run` + `vite build`).
- k6: `k6 inspect k6/webhook-load-test.js` pass.
