# frontend/AGENT_RULES.md — React + TypeScript Architecture Rules

> **Phạm vi áp dụng:** Toàn bộ mã nguồn bên trong thư mục `frontend/`.
> **Tech Stack:** React 18+, TypeScript (Strict Mode), Vite, Axios.

---

## 1. Kiến trúc phân lớp rõ ràng (Separation of Concerns)

Luồng dữ liệu & phụ thuộc một chiều bắt buộc:

```text
pages/  --->  components/  --->  hooks/  --->  services/  --->  axiosClient
  |               |                |              |
  +---------------+----------------+--------------+--->  types/  (Single Source from docs/API_CONTRACT.md)
```

### Nhiệm vụ từng thư mục trong `src/`:

1. **`src/types/`**
   - Định nghĩa toàn bộ TypeScript `interface` và `type` khớp **100%** với `docs/API_CONTRACT.md`.
   - **CẤM dùng `any`** (kể cả `as any` hoặc `: any`). Sử dụng `unknown` + type guard nếu cần xử lý dữ liệu chưa rõ kiểu.

2. **`src/services/`**
   - Chứa `axiosClient.ts` và các file service theo domain (ví dụ: `healthService.ts`, `userService.ts`).
   - Chỉ chứa các hàm gọi API thuần túy qua `axiosClient`, trả về dữ liệu đã bóc tách kiểu chuẩn (`Promise<T>` hoặc `Promise<PageResponse<T>>`).
   - Không chứa React hooks hay UI logic.

3. **`src/hooks/`**
   - Custom React hooks quản lý server state / loading / error / mutations (ví dụ: `useHealthCheck.ts`).
   - Gọi xuống `src/services/` và cung cấp dữ liệu + trạng thái cho `components/` và `pages/`.

4. **`src/components/` & `src/pages/`**
   - `src/components/common/`: Các UI component tái sử dụng dùng chung toàn app (Button, Modal, Table, Alert...).
   - `src/pages/`: Các màn hình chính gắn với routing.
   - Chỉ lo hiển thị UI và bắt sự kiện người dùng, lấy/gửi dữ liệu thông qua `src/hooks/`.
   - **CẤM TUYỆT ĐỐI** import hoặc gọi `axios`, `axiosClient`, hay `fetch` trực tiếp bên trong `components/` hoặc `pages/`.

5. **`src/utils/`**
   - Pure helper functions (format ngày giờ, format tiền tệ, validate client-side...), không gọi API và không chứa JSX.

---

## 2. Guardrails (Các Luật Cấm Nghiêm Ngặt)

1. **CẤM `any`:** Tuân thủ TypeScript `strict: true`. Mọi API request, response, error, props, state đều phải có kiểu tường minh.
2. **CẤM gọi API trực tiếp trong UI:** `components/` và `pages/` không được import `axios`, `axiosClient`, hoặc gọi `fetch`. Phải đi qua `hooks/` -> `services/`.
3. **CẤM tự định nghĩa lệch Contract:** Trước khi tạo hoặc sửa bất kỳ file nào trong `src/types/` hay `src/services/`, bắt buộc đọc `docs/API_CONTRACT.md`.
4. **Chuẩn hóa xử lý lỗi:** Mọi lỗi API từ `axiosClient` đều được chuẩn hóa từ `ApiResponse.errors` / `ApiResponse.message` thông qua `ApiClientError`.

---

## 3. Quy ước đặt tên (Naming Conventions)

- **Types:** `PascalCase`, hậu tố `.types.ts` (vd: `api.types.ts`, `health.types.ts`).
- **Services:** `camelCase`, hậu tố `Service.ts` (vd: `healthService.ts`).
- **Hooks:** `camelCase` bắt đầu bằng `use`, hậu tố `.ts` (vd: `useHealthCheck.ts`).
- **Components & Pages:** `PascalCase`, hậu tố `.tsx` (vd: `HealthStatusCard.tsx`, `HomePage.tsx`).
- **Tests:** Đặt trong thư mục `__tests__/` cùng cấp với module hoặc hậu tố `.test.ts` / `.test.tsx` (vd: `src/services/__tests__/healthService.test.ts`).

---

## 4. Quy chuẩn Testing (Gen Code -> Gen Test & Regression Check)

Mọi thay đổi nghiệp vụ trong `frontend/` **BẮT BUỘC** thực hiện theo vòng lặp **Gen Code -> Gen Test -> Full Regression Check**:

1. **Công cụ chuẩn:** Vitest + `@testing-library/react` + `@testing-library/jest-dom` + `jsdom` (setup tại `src/test/setup.ts`).
2. **Phạm vi Test bắt buộc theo từng lớp:**
   - `src/services/__tests__/*.test.ts`: Kiểm tra gọi đúng endpoint/method/params và trả về đúng dữ liệu bóc tách từ `ApiResponse<T>`, cũng như chuẩn hóa lỗi `ApiClientError`.
   - `src/hooks/__tests__/*.test.ts`: Kiểm tra các chuyển trạng thái `loading`, `data`, `error` bằng `renderHook` (mock ở lớp `services/`).
   - `src/components/**/__tests__/*.test.tsx` & `src/pages/__tests__/*.test.tsx`: Kiểm tra render, tương tác người dùng, và hiển thị thông báo lỗi (mock ở lớp `hooks/` hoặc `services/`).
   - `src/utils/__tests__/*.test.ts`: Unit test cho các pure helper functions.
3. **Chống Hồi Quy (Regression Gate):**
   - Sau mỗi task, **BẮT BUỘC** chạy `npm run check` (`tsc --noEmit` + `vitest run` + `vite build`) để đảm bảo không vỡ type, không hỏng test cũ và build production thành công.
   - **CẤM** dùng `it.skip` / `describe.skip` hoặc xóa test cũ để bỏ qua lỗi hồi quy.
   - Không dùng `any` trong cả file test.
