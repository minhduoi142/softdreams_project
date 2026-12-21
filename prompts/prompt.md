Hãy đóng vai Principal Full-Stack Architect. Dự án hiện tại của tôi được tổ chức theo cấu trúc thư mục gốc (Root Workspace) chứa đồng thời cả 2 thư mục con: `backend/` (Java Spring Boot) và `frontend/` (React TypeScript).

Nhiệm vụ của bạn trong phiên làm việc này là **khởi tạo toàn bộ Hệ thống Tài liệu Kiến trúc (SDA, SDD), Bộ Quy tắc Phân tầng cho AI Agent (Root Rules + Per-Service Rules), Quy trình làm việc chuẩn (Spec-Driven Workflow), và Bộ khung Base Code nền tảng** cho cả `backend/` và `frontend/`.

Hãy thực hiện tuần tự và tạo đầy đủ các file thực tế vào workspace theo 3 phần sau:

---

### PHẦN 1: HỆ THỐNG TÀI LIỆU & RULES TẠI THƯ MỤC GỐC (ROOT `/`)

1. **`AGENT_RULES.md` (và đồng bộ sang `CLAUDE.md` / `.cursorrules` tại root):**
   - Định nghĩa ranh giới thư mục: Mọi thay đổi ở `backend/` phải tuân theo `backend/AGENT_RULES.md`; mọi thay đổi ở `frontend/` phải tuân theo `frontend/AGENT_RULES.md`.
   - **Quy trình làm việc bắt buộc 5 bước (End-to-End Spec-Driven Workflow) cho mọi tính năng mới:**
     - *Bước 1 (Spec-First - SDD):* Khi nhận yêu cầu tính năng mới, KHÔNG viết code ngay. Copy mẫu từ `docs/SDD_TEMPLATE.md` để tạo `docs/sdd/<ten-tinh-nang>.md` gồm: Thiết kế Database, API Contract (Endpoint, Request/Response JSON, Mã lỗi), và Luồng UI/State phía React. Dừng lại chờ tôi duyệt.
     - *Bước 2 (Backend Implementation):* Sau khi SDD được duyệt, thực thi code trong `backend/` theo đúng luật 3-layer tại `backend/AGENT_RULES.md`.
     - *Bước 3 (Contract Sync):* Cập nhật chi tiết API mới và TypeScript Interfaces tương ứng vào `docs/API_CONTRACT.md` (nguồn sự thật duy nhất - Single Source of Truth giữa BE và FE).
     - *Bước 4 (Frontend Implementation):* Đọc `docs/API_CONTRACT.md` và thực thi code trong `frontend/` theo đúng luật kiến trúc tại `frontend/AGENT_RULES.md`.
     - *Bước 5 (Cross-Check):* Đối chiếu lại kiểu dữ liệu giữa Java DTO (BE) và TypeScript Interface (FE) đảm bảo khớp 100%, không lệch tên trường hay kiểu dữ liệu.

2. **`docs/SDA.md` (Software Design & Architecture tổng thể):**
   - Mô tả kiến trúc giao tiếp Client-Server: React (Vite/TS) gọi RESTful API (`/api/v1/...`) tới Spring Boot (Java 21+).
   - Định nghĩa **Hợp đồng JSON chuẩn toàn hệ thống (`ApiResponse<T>`)** dùng chung cho mọi API:
     `{ "status": number, "message": string, "data": T, "timestamp": string, "errors": Record<string, string> | null }`.
   - Quy định xử lý CORS, Authentication (JWT Bearer Token), và quy tắc versioning API.

3. **`docs/SDD_TEMPLATE.md`:**
   - Mẫu tài liệu đặc tả tính năng chuẩn gồm 4 mục: (1) Mục tiêu & Business Rules, (2) Database Schema, (3) API Contract & TypeScript Types, (4) UI Components & User Flow.

4. **`docs/API_CONTRACT.md`:**
   - File tổng hợp danh sách API đã hoàn thành và TypeScript Interfaces dùng chung để FE luôn đọc trước khi code.

---

### PHẦN 2: QUY TẮC & BASE CODE CHO `backend/` (JAVA SPRING BOOT 3-LAYER)

1. **Tạo `backend/AGENT_RULES.md` với các luật nghiêm ngặt:**
   - **Kiến trúc 3 tầng:** `controller` -> `service` (Bắt buộc tách `Service` interface ở `*.service` và `ServiceImpl` ở `*.service.impl`) -> `repository`.
   - **Guardrails (Luật cấm):**
     - Cấm inject `Repository` trực tiếp vào `Controller`.
     - Cấm inject `ServiceImpl` trực tiếp; `Controller` và các `Service` khác CHỈ được inject `Service` interface.
     - Cấm để lộ JPA `@Entity` ra khỏi tầng `Service` (bắt buộc map sang `ResponseDTO`).
     - Cấm viết business logic trong `Controller`.
     - Bắt buộc dùng Constructor Injection (`@RequiredArgsConstructor`), cấm `@Autowired` trên field.
     - Cấm dùng `@Data` trên JPA `@Entity` (chỉ dùng `@Getter`, `@Setter`).

2. **Dựng Base Code chuẩn trong `backend/src/main/java/com/app/backend/`** (tự điều chỉnh package nếu `backend/` đã có sẵn `pom.xml`/`build.gradle`):
   - `config/CorsConfig.java`: Mở CORS cho `http://localhost:5173` và `http://localhost:3000`.
   - `config/JpaAuditingConfig.java`: Bật `@EnableJpaAuditing`.
   - `entity/BaseEntity.java`: `@MappedSuperclass` chứa `id`, `createdAt`, `updatedAt`.
   - `dto/response/ApiResponse.java` & `PageResponse.java`: Khớp 100% với `docs/SDA.md`.
   - `dto/request/PageRequestDTO.java`: Chuẩn hóa tham số phân trang/sắp xếp.
   - `exception/BusinessException.java`, `ResourceNotFoundException.java`, `GlobalExceptionHandler.java` (`@RestControllerAdvice` bắt lỗi Validation, Business, 404, 500 trả về `ApiResponse`).
   - `service/HealthCheckService.java` & `service/impl/HealthCheckServiceImpl.java` & `controller/HealthCheckController.java`: Endpoint mẫu `GET /api/v1/health` minh họa chuẩn kiến trúc 3-layer.
   - Tạo sẵn các package trống có file `.gitkeep`: `mapper/`, `repository/`, `util/`.

---

### PHẦN 3: QUY TẮC & BASE CODE CHO `frontend/` (REACT TYPESCRIPT)

1. **Tạo `frontend/AGENT_RULES.md` với các luật nghiêm ngặt:**
   - **Kiến trúc phân lớp rõ ràng (Separation of Concerns):**
     - `src/types/`: Định nghĩa TypeScript Interfaces khớp 100% với `docs/API_CONTRACT.md` (cấm dùng `any`).
     - `src/services/` (hoặc `src/api/`): Các hàm gọi API thuần túy qua Axios instance, trả về dữ liệu đã bóc tách kiểu chuẩn. CẤM gọi `axios`/`fetch` trực tiếp bên trong UI Component.
     - `src/hooks/`: Custom hooks (quản lý server state / loading / error) gọi xuống `services/`.
     - `src/components/` & `src/pages/`: Chỉ lo hiển thị UI và bắt sự kiện người dùng, gọi dữ liệu thông qua `hooks/`.

2. **Dựng Base Code chuẩn trong `frontend/src/`** (tự nhận diện cấu trúc nếu `frontend/` đã được khởi tạo bằng Vite/CRA):
   - `src/types/api.types.ts`: Định nghĩa generic `ApiResponse<T>` và `PageResponse<T>` khớp 100% với `ApiResponse.java` ở Backend.
   - `src/services/axiosClient.ts`: Cấu hình Axios instance (`baseURL: import.meta.env.VITE_API_URL || 'http://localhost:8080/api/v1'`), kèm Request Interceptor (tự gắn Bearer token) và Response Interceptor (tự động bóc tách `response.data`, chuẩn hóa thông báo lỗi từ `ApiResponse.errors` / `ApiResponse.message`).
   - `src/services/healthService.ts`: Service mẫu gọi `GET /health` để kiểm tra kết nối BE-FE.
   - Tạo sẵn các thư mục chuẩn kèm `.gitkeep`: `src/hooks/`, `src/components/common/`, `src/pages/`, `src/utils/`.

---

### YÊU CẦU THỰC THI NGAY BÂY GIỜ:
1. Tạo toàn bộ hệ thống file ở **Phần 1, Phần 2 và Phần 3** (nếu thư mục `backend/` hoặc `frontend/` chưa có code khung project, hãy tạo sẵn cấu trúc thư mục đầy đủ từ gốc để sẵn sàng gắn với Spring Initializr / Vite).
2. Kiểm tra chéo đảm bảo `ApiResponse` ở Java và TypeScript khớp nhau từng tên trường và kiểu dữ liệu.
3. Sau khi hoàn tất, in ra sơ đồ cây thư mục tổng thể của dự án và ví dụ 1 câu lệnh ngắn gọn để tôi bắt đầu giao tính năng đầu tiên cho bạn theo đúng quy trình 5 bước.