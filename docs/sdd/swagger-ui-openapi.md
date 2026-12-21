# SDD: Swagger UI & OpenAPI 3 Documentation

> **Trạng thái:** Approved  
> **Ngày tạo:** 2026-12-16  
> **Tính năng:** `swagger-ui-openapi`  
> **File liên quan:** [`docs/SDA.md`](../SDA.md), [`docs/API_CONTRACT.md`](../API_CONTRACT.md), [`AGENT_RULES.md`](../../AGENT_RULES.md)

---

## 1. Mục tiêu & Business Rules

### 1.1. Mục tiêu
Tích hợp **Springdoc OpenAPI (Swagger UI)** vào `backend/` để tự động sinh tài liệu REST API chuẩn OpenAPI 3 và cho phép developer/tester thử nghiệm trực tiếp các endpoint (`/api/v1/**`) trên trình duyệt.

### 1.2. Phạm vi (Scope)
- **In-scope:**
  - Thêm dependency `org.springdoc:springdoc-openapi-starter-webmvc-ui` (phiên bản `2.8.5`, tương thích Spring Boot `3.4.3`) vào `backend/pom.xml`.
  - Tạo `config/OpenApiConfig.java` cấu hình metadata OpenAPI (`title`, `version`, `description`, `servers`).
  - Cấu hình `springdoc` trong `backend/src/main/resources/application.yml` (`swagger-ui.path=/swagger-ui.html`, `api-docs.path=/v3/api-docs`, `tags-sorter`, `operations-sorter`).
  - Bổ sung OpenAPI annotations (`@Tag`, `@Operation`, `@Parameter`) trên 5 Controllers (`HealthCheckController`, `WebhookController`, `InvoiceController`, `WebhookAdminController`, `SimulatorController`) và `@Schema` mô tả ví dụ trên các DTO chính (bao gồm 3 headers `X-Event-Id`, `X-Timestamp`, `X-Signature` trên `WebhookController`).
- **Out-of-scope:**
  - Không thay đổi cấu trúc JSON `ApiResponse<T>` hay logic nghiệp vụ các API hiện có.
  - Không thay đổi code `frontend/` (React Dashboard).

### 1.3. Business Rules & Technical Guardrails
1. **Không phá vỡ `GlobalExceptionHandler` & `ApiResponse<T>`:**
   - Phiên bản `springdoc-openapi-starter-webmvc-ui:2.8.5` tương thích Spring Boot 3.4.x / Spring Framework 6.2; đảm bảo các endpoint `/v3/api-docs` và `/swagger-ui/**` không bị `GlobalExceptionHandler` chặn hoặc bọc sai định dạng khi Springdoc trả tài liệu OpenAPI.
2. **Đường dẫn truy cập chuẩn:**
   - Swagger UI: `/swagger-ui.html` (redirect `302` -> `/swagger-ui/index.html`)
   - OpenAPI JSON Spec: `/v3/api-docs`
3. **Tuân thủ `backend/AGENT_RULES.md`:**
   - Chỉ thêm metadata/annotations ở tầng `config/`, `controller/`, `dto/`; không thay đổi luồng 3-layer hay đưa logic vào Controller.

---

## 2. Database Schema

- **Không có thay đổi Database** (tính năng chỉ bổ sung tài liệu OpenAPI ở tầng HTTP/Web).

---

## 3. API Contract & TypeScript Types

### 3.1. Endpoints mới được mở bởi Springdoc
| Endpoint | Method | Mô tả | Response |
| :--- | :--- | :--- | :--- |
| `/swagger-ui.html` | `GET` | Giao diện Swagger UI (redirect tới `/swagger-ui/index.html`) | `302 Found` |
| `/swagger-ui/index.html` | `GET` | Trang HTML Swagger UI tương tác | `200 OK` (`text/html`) |
| `/v3/api-docs` | `GET` | Tài liệu đặc tả OpenAPI JSON cho toàn bộ `/api/v1/**` | `200 OK` (`application/json`) |

### 3.2. Ảnh hưởng tới API Contract hiện tại
- Toàn bộ hợp đồng `/api/v1/**` và TypeScript Interfaces trong [`docs/API_CONTRACT.md`](../API_CONTRACT.md) **giữ nguyên 100%**.

---

## 4. UI Components & User Flow

- **Không thay đổi `frontend/`**.
- **Luồng sử dụng Swagger UI:**
  1. Khởi động Backend (`mvn spring-boot:run`) -> truy cập `http://localhost:8080/swagger-ui.html`.
  2. Xem các nhóm API được phân chia rõ theo Tag: `Health Check`, `Invoices`, `Webhook Ingestion`, `Webhook Simulator`, `Webhook Admin`.
  3. Dùng nút **Try it out** trên `POST /api/v1/invoices` hoặc `POST /api/v1/simulator/sign-and-send` để test trực tiếp với giá trị mẫu có sẵn.

---

## 5. Test Plan & Regression Scope (Gen Code -> Gen Test -> Regression Check)

### 5.1. Backend Test Cases (`backend/src/test/java/com/Minh/backend/`)
- **Integration Test (`SwaggerOpenApiIntegrationTest.java`):**
  - `GET /v3/api-docs` trả về HTTP `200 OK`, chứa `openapi`, `info.title`, và đầy đủ các paths `/api/v1/health`, `/api/v1/invoices`, `/api/v1/webhooks/{provider}`, `/api/v1/simulator/sign-and-send`, `/api/v1/admin/webhooks`, `/api/v1/admin/webhooks/{id}/replay`.
  - `GET /swagger-ui/index.html` trả về HTTP `200 OK` và nội dung HTML Swagger UI.
  - `GET /swagger-ui.html` trả về `302 Found` redirect sang `/swagger-ui/index.html`.

### 5.2. Frontend Test Cases
- Không phát sinh code mới ở `frontend/`, nhưng vẫn chạy `npm run check` nếu cần xác nhận toàn repo xanh.

### 5.3. Regression Impact Check
- Chạy lại toàn bộ `mvn test` để xác nhận **25 tests hiện có + test mới của Swagger** đều PASS, đặc biệt kiểm tra `GlobalExceptionHandlerTest` và `WebhookEngineIntegrationTest` không bị ảnh hưởng bởi Springdoc auto-configuration.
