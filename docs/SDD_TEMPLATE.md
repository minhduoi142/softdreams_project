# SDD: [Tên Tính Năng]

> **Trạng thái:** Draft / Pending Review / Approved  
> **Ngày tạo:** YYYY-MM-DD  
> **File liên quan:** `docs/SDA.md`, `docs/API_CONTRACT.md`

---

## 1. Mục tiêu & Business Rules

### 1.1. Mục tiêu
- Mô tả ngắn gọn bài toán và giá trị mang lại của tính năng.

### 1.2. Phạm vi (Scope)
- **In-scope:** Các chức năng sẽ thực hiện trong phạm vi SDD này.
- **Out-of-scope:** Các phần chưa làm trong phạm vi này.

### 1.3. Business Rules & Validation
- Rule 1: ...
- Rule 2: ...
- Edge cases & Phân quyền (ai được phép thực hiện thao tác nào): ...

---

## 2. Database Schema

### 2.1. Bảng mới / Thay đổi bảng hiện có
Mô tả tên bảng, cột, kiểu dữ liệu, ràng buộc (`PRIMARY KEY`, `NOT NULL`, `UNIQUE`, `FOREIGN KEY`), và `INDEX`.

| Cột | Kiểu dữ liệu (SQL) | Ràng buộc | Mô tả |
| :--- | :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` | Kế thừa từ `BaseEntity` |
| `created_at` | `TIMESTAMP` | `NOT NULL` | Kế thừa từ `BaseEntity` |
| `updated_at` | `TIMESTAMP` | `NOT NULL` | Kế thừa từ `BaseEntity` |

### 2.2. Quan hệ (Relationships)
- Ví dụ: `table_a.b_id` -> `table_b.id` (ManyToOne).

---

## 3. API Contract & TypeScript Types

### 3.1. Danh sách Endpoint

#### `[METHOD] /api/v1/...`
- **Mô tả:** ...
- **Auth Required:** Yes / No (Role: ...)
- **Query Params / Path Variables:** ...
- **Request Body JSON:**
```json
{
}
```
- **Response Body JSON (200 / 201) — theo chuẩn `ApiResponse<T>`:**
```json
{
  "status": 200,
  "message": "Success",
  "data": {},
  "timestamp": "2026-12-16T04:37:50.123Z",
  "errors": null
}
```
- **Mã lỗi có thể trả về:**
  - `400 Bad Request`: ...
  - `404 Not Found`: ...

### 3.2. Java DTOs (Backend) & TypeScript Interfaces (Frontend)
Đảm bảo khớp 100% tên trường và kiểu dữ liệu trước khi code:

```java
// Backend: com.Minh.backend.dto.request / response
```

```typescript
// Frontend: src/types/<domain>.types.ts
```

---

## 4. UI Components & User Flow

### 4.1. Cấu trúc Files phía Frontend
- `src/types/...`
- `src/services/...`
- `src/hooks/...`
- `src/components/...`
- `src/pages/...`

### 4.2. Sơ đồ State & Luồng người dùng (User Flow)
1. Người dùng truy cập trang `...` -> Custom hook `use...` gọi `...Service` -> hiển thị trạng thái loading.
2. Khi API thành công -> render danh sách / form -> cập nhật UI.
3. Khi API lỗi -> hiển thị thông báo lỗi chuẩn hóa từ `ApiResponse.message` / `ApiResponse.errors`.

---

## 5. Test Plan & Regression Scope (Kế hoạch Gen Test & Chống Hồi Quy)

### 5.1. Backend Test Cases (`backend/src/test/java/...`)
- **Unit Test (`*ServiceImplTest`):**
  - Happy path: ...
  - Business/Edge cases (`BusinessException`, `ResourceNotFoundException`): ...
- **Controller / Integration Test (`*ControllerTest`):**
  - `200`/`201` với cấu trúc `ApiResponse<T>` chuẩn.
  - `400 Bad Request` khi `@Valid` thất bại (kiểm tra `errors` map).
  - `404 Not Found` / `401 Unauthorized` / `403 Forbidden` (nếu có).

### 5.2. Frontend Test Cases (`frontend/src/**/__tests__/`)
- **Service Test (`*Service.test.ts`):** Verify endpoint, payload gửi đi, và dữ liệu bóc tách từ `ApiResponse<T>`.
- **Hook Test (`use*.test.ts`):** Verify các trạng thái `loading`, `data`, `error`.
- **Component/Page Test (`*.test.tsx`):** Verify render, user interaction, và hiển thị lỗi.

### 5.3. Regression Impact Check (Ảnh hưởng luồng cũ)
- Liệt kê các module/API/component hiện có liên quan đến thay đổi này: ...
- Command kiểm tra hồi quy bắt buộc sau khi hoàn thành:
  - Backend: `mvn test`
  - Frontend: `npm run check` (`tsc --noEmit` + `vitest run` + `vite build`)
