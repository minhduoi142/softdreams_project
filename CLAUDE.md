# AGENT_RULES.md — Root Workspace Rules & Spec-Driven Workflow

> **Vai trò:** Đây là tài liệu quy tắc cấp cao nhất cho toàn bộ Monorepo (`backend/` + `frontend/`). Mọi AI Agent và Developer làm việc trong repo này **BẮT BUỘC** tuân thủ nghiêm ngặt các quy tắc dưới đây.

---

## 1. Ranh giới thư mục & Phân cấp Rules (Directory Boundaries)

Workspace gốc chứa đồng thời 2 service độc lập và hệ thống tài liệu chung:

| Thư mục | Công nghệ | File Rules bắt buộc phải đọc trước khi sửa code |
| :--- | :--- | :--- |
| `/` & `docs/` | Architecture & Contracts | `AGENT_RULES.md` (file này), `docs/SDA.md`, `docs/API_CONTRACT.md` |
| `backend/` | Java 21 + Spring Boot (3-Layer) | [`backend/AGENT_RULES.md`](./backend/AGENT_RULES.md) |
| `frontend/` | React + TypeScript + Vite | [`frontend/AGENT_RULES.md`](./frontend/AGENT_RULES.md) |

- **Luật ranh giới:**
  - Mọi thay đổi trong `backend/` **BẮT BUỘC** tuân theo `backend/AGENT_RULES.md`.
  - Mọi thay đổi trong `frontend/` **BẮT BUỘC** tuân theo `frontend/AGENT_RULES.md`.
  - **NGHIÊM CẤM** thay đổi cấu trúc Response JSON chuẩn (`ApiResponse<T>`) hoặc thay đổi API Contract mà không cập nhật `docs/SDA.md` / `docs/API_CONTRACT.md`.

---

## 2. Quy trình làm việc bắt buộc 5 bước (Spec-Driven + Gen Code -> Gen Test)

Khi nhận yêu cầu xây dựng hoặc chỉnh sửa bất kỳ tính năng nào, AI Agent **KHÔNG ĐƯỢC PHÉP** nhảy thẳng vào viết code. Phải thực hiện tuần tự đúng **5 bước** kèm vòng lặp **Gen Code -> Gen Test -> Regression Check** sau:

### Bước 1: Spec-First (SDD — Software Design Document)
- Đọc `docs/SDA.md` và `docs/API_CONTRACT.md` để nắm bối cảnh và các luồng hiện hữu.
- Sao chép mẫu từ `docs/SDD_TEMPLATE.md` để tạo file đặc tả mới tại `docs/sdd/<ten-tinh-nang>.md` (dùng kebab-case, ví dụ: `docs/sdd/user-authentication.md`).
- Nội dung SDD phải làm rõ đầy đủ 5 phần:
  1. Mục tiêu & Business Rules (Validation, Edge cases, Phân quyền).
  2. Thiết kế Database (Bảng, cột, kiểu dữ liệu, khóa ngoại, index).
  3. API Contract (HTTP Method, Endpoint `/api/v1/...`, Request/Response JSON theo `ApiResponse<T>`, Mã lỗi HTTP/Business, và TypeScript Interfaces tương ứng).
  4. Luồng UI/State phía React (Pages, Components, Custom Hooks, State transitions).
  5. **Test Plan & Regression Scope** (Các test case mới cần sinh và các luồng cũ có nguy cơ bị ảnh hưởng).
- **DỪNG LẠI** và trình bày bản SDD cho người dùng duyệt. **CHỈ chuyển sang Bước 2 sau khi được người dùng xác nhận đồng ý.**

### Bước 2: Backend Implementation -> Gen Test -> Regression Check
- Đọc lại `backend/AGENT_RULES.md`.
- **Gen Code:** Thực thi code trong `backend/` theo đúng kiến trúc 3 tầng:
  `Controller` -> `Service` (Interface) -> `ServiceImpl` -> `Repository` (+ `Entity`, `DTO`, `Mapper`, `Exception`).
- **Gen Test:** Viết ngay Unit Test (`*ServiceImplTest.java`) và Controller/Integration Test (`*ControllerTest.java`) bao phủ happy path, validation, business errors, edge cases.
- **Regression Check:** Chạy toàn bộ test suite Backend (`mvn test`) để đảm bảo **100% test mới và test cũ đều PASS**.

### Bước 3: Contract Sync (Single Source of Truth)
- Sau khi hoàn tất và pass test ở Backend, cập nhật ngay chi tiết API mới (Endpoint, Request/Response DTO JSON, Error Codes) và **TypeScript Interfaces tương ứng** vào `docs/API_CONTRACT.md`.
- `docs/API_CONTRACT.md` là **Nguồn sự thật duy nhất (Single Source of Truth)** giữa Backend và Frontend.

### Bước 4: Frontend Implementation -> Gen Test -> Regression Check
- Đọc `docs/API_CONTRACT.md` và `frontend/AGENT_RULES.md`.
- **Gen Code:** Thực thi code trong `frontend/` theo đúng phân lớp:
  `src/types/` -> `src/services/` -> `src/hooks/` -> `src/components/` & `src/pages/`.
- **Gen Test:** Viết ngay Vitest / React Testing Library tests cho `services/`, `hooks/`, và `components/`/`pages/` mới hoặc được sửa đổi.
- **Regression Check:** Chạy `npm run check` (`typecheck` + `vitest run` + `build`) để đảm bảo **100% test mới, test cũ, type-check và build đều PASS**.

### Bước 5: Cross-Check & Full Regression Gate
- Rà soát đối chiếu 1-1 giữa **Java DTO (`backend/`)**, **`docs/API_CONTRACT.md`**, và **TypeScript Interface (`frontend/`)**:
  - Khớp 100% tên trường (camelCase).
  - Khớp 100% kiểu dữ liệu (`Long`/`Integer`/`Double` ↔ `number`, `String`/`Instant`/`LocalDateTime` ↔ `string`, `Boolean` ↔ `boolean`, `List<T>` ↔ `T[]`, `Map<K,V>` ↔ `Record<K, V>`, nullable ↔ `| null` hoặc `?`).
  - Khớp cấu trúc `ApiResponse<T>` và `PageResponse<T>`.
- Xác nhận toàn bộ regression suite của cả `backend/` và `frontend/` đều xanh sau lần sửa code cuối cùng trước khi báo cáo hoàn thành.

---

## 3. Quy tắc Gen Code -> Gen Test & Chống Hồi Quy (Regression Guardrails)

1. **Không có Code không kèm Test:** Mọi task thêm tính năng, sửa bug, hoặc refactor logic nghiệp vụ **BẮT BUỘC** phải kèm test mới hoặc cập nhật test tương ứng.
2. **Chạy toàn bộ Test Suite (Full Suite), không chỉ chạy test mới:** Sau mỗi task ở `backend/` hoặc `frontend/`, phải chạy lại toàn bộ suite để phát hiện sớm việc phá vỡ luồng/logic cũ.
3. **CẤM xóa, disable (`@Disabled`, `.skip`), hoặc nới lỏng assertion của test cũ:**
   - Nếu một test cũ bị fail sau khi code tính năng mới, mặc định coi là **code mới đang làm hỏng logic cũ (regression bug)** và phải sửa code mới.
   - Chỉ được sửa test cũ khi yêu cầu thay đổi nghiệp vụ đã được mô tả rõ và duyệt trong SDD, đồng thời phải giải thích rõ trong báo cáo.
4. **Test độc lập & lặp lại được (Deterministic):** Không phụ thuộc thứ tự chạy test, không phụ thuộc dữ liệu ngoài môi trường; Backend test dùng H2/Mock theo chuẩn, Frontend test mock network/service ở biên phù hợp.
