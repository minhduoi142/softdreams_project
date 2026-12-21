# Software Design & Architecture (SDA)

## 1. Tổng quan Kiến trúc Hệ thống

Hệ thống được xây dựng theo mô hình **Client-Server tách biệt (Decoupled Monorepo)**:

- **Frontend (Client):** React + TypeScript + Vite, giao tiếp với Backend qua giao thức HTTP/HTTPS sử dụng RESTful JSON API.
- **Backend (Server):** Java 21+ / Spring Boot 3.x tổ chức theo kiến trúc **3-Layer** (`Controller` -> `Service` -> `Repository`).
- **Single Source of Truth:** Mọi hợp đồng API giữa FE và BE được chuẩn hóa tại [`docs/API_CONTRACT.md`](./API_CONTRACT.md).

```text
+---------------------------+        RESTful API (/api/v1/...)        +----------------------------------+
|   Frontend (React + TS)   |  <===================================>  |   Backend (Spring Boot 3-Layer)  |
|  pages -> hooks ->        |     JSON wrapped in ApiResponse<T>      |  Controller -> Service ->        |
|  services -> axiosClient  |     Header: Authorization: Bearer ...   |  ServiceImpl -> Repository -> DB |
+---------------------------+                                         +----------------------------------+
```

---

## 2. Hợp đồng JSON chuẩn toàn hệ thống (`ApiResponse<T>`)

Mọi API Endpoint trả về từ Backend (bao gồm cả thành công và thất bại từ `GlobalExceptionHandler`) **BẮT BUỘC** phải bọc trong cấu trúc JSON chuẩn `ApiResponse<T>`:

```json
{
  "status": 200,
  "message": "Success",
  "data": {},
  "timestamp": "2026-12-16T04:37:50.123Z",
  "errors": null
}
```

### Mô tả từng trường:

| Trường | Kiểu Java | Kiểu TypeScript | Mô tả |
| :--- | :--- | :--- | :--- |
| `status` | `int` | `number` | HTTP status code (vd: `200`, `201`, `400`, `401`, `403`, `404`, `500`). |
| `message` | `String` | `string` | Thông báo ngắn gọn mô tả kết quả xử lý hoặc lỗi tổng quát. |
| `data` | `T` (nullable) | `T` | Payload dữ liệu trả về. Trả về `null` khi lỗi hoặc không có payload. |
| `timestamp` | `Instant` (ISO-8601 String) | `string` | Thời điểm tạo response theo chuẩn UTC ISO-8601 (`YYYY-MM-DDTHH:mm:ss.sssZ`). |
| `errors` | `Map<String, String>` (nullable) | `Record<string, string> \| null` | Map chi tiết lỗi theo từng field (chủ yếu cho lỗi Validation `400`), mặc định là `null` khi thành công hoặc lỗi không theo field. |

---

## 3. Hợp đồng Phân trang chuẩn (`PageResponse<T>` & `PageRequestDTO`)

### Query Parameters đầu vào (Frontend -> Backend)
Các endpoint danh sách có phân trang sử dụng bộ tham số chuẩn:
- `page`: `number` (0-based index, mặc định `0`)
- `size`: `number` (kích thước trang, mặc định `10`, tối đa `100`)
- `sortBy`: `string` (tên field cần sắp xếp, mặc định `"createdAt"`)
- `sortDir`: `"asc" | "desc"` (chiều sắp xếp, mặc định `"desc"`)

### Response Payload `data` cho dữ liệu phân trang (`PageResponse<T>`):

```json
{
  "content": [],
  "page": 0,
  "size": 10,
  "totalElements": 0,
  "totalPages": 0,
  "first": true,
  "last": true
}
```

---

## 4. Quy định Versioning API

- Tiền tố chuẩn cho mọi endpoint: `/api/v1/...` (ví dụ: `/api/v1/health`, `/api/v1/users`).
- Tên resource dùng danh từ số nhiều, dạng `kebab-case` (ví dụ: `/api/v1/order-items`).
- Khi có breaking change không tương thích ngược, tăng version trên URL sang `/api/v2/...` thay vì phá vỡ hợp đồng của `/api/v1/...`.

---

## 5. Quy định CORS (Cross-Origin Resource Sharing)

Backend cấu hình CORS tập trung tại `config/CorsConfig.java`:
- **Allowed Origins (Development):**
  - `http://localhost:5173` (Vite default)
  - `http://localhost:3000` (CRA / custom dev server)
- **Allowed Methods:** `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS`.
- **Allowed Headers:** `Authorization`, `Content-Type`, `Accept`, `Origin`, `X-Requested-With`.
- **Allow Credentials:** `true`.
- **Max Age:** `3600` seconds.

---

## 6. Quy định Authentication & Authorization (JWT Bearer Token)

- **Cơ chế:** Stateless authentication sử dụng **JWT (JSON Web Token)** qua HTTP Header:
  `Authorization: Bearer <access_token>`
- **Phía Frontend (`axiosClient.ts`):**
  - Request Interceptor tự động đọc `access_token` từ storage và gắn header `Authorization: Bearer <token>` nếu tồn tại.
  - Khi nhận `401 Unauthorized`, Frontend xử lý làm mới token (nếu có flow refresh) hoặc xóa token và điều hướng về trang đăng nhập.
- **Phía Backend:**
  - Các endpoint public (như `/api/v1/health`, `/api/v1/auth/**`) được khai báo whitelist rõ ràng trong Security config khi tích hợp Spring Security.
  - Mọi endpoint bảo vệ đều phải kiểm tra JWT và trả về mã chuẩn `401` (chưa xác thực) hoặc `403` (không đủ quyền) bọc trong `ApiResponse<Void>`.

---

## 7. Quy ước Xử lý Lỗi tập trung

Backend sử dụng `@RestControllerAdvice` (`GlobalExceptionHandler`) để chuẩn hóa toàn bộ exception thành `ApiResponse`:
- `400 Bad Request`: Lỗi validation `@Valid` (`errors` chứa `{ fieldName: errorMessage }`) hoặc `BusinessException`.
- `401 Unauthorized`: Thiếu hoặc token không hợp lệ / hết hạn.
- `403 Forbidden`: Không có quyền truy cập tài nguyên.
- `404 Not Found`: `ResourceNotFoundException`.
- `500 Internal Server Error`: Lỗi hệ thống không mong muốn (không làm lộ stack trace nhạy cảm ra response).
