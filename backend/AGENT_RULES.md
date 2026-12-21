# backend/AGENT_RULES.md — Spring Boot 3-Layer Architecture Rules

> **Phạm vi áp dụng:** Toàn bộ mã nguồn bên trong thư mục `backend/`.
> **Base Package:** `com.Minh.backend` (Java 21+, Spring Boot 3.x).

---

## 1. Kiến trúc 3 tầng chuẩn (3-Layer Architecture)

Luồng phụ thuộc một chiều bắt buộc:

```text
Controller  --->  Service (Interface)  <---  ServiceImpl  --->  Repository  --->  Entity
    |                    |                        |
    v                    v                        v
Request/Response DTO   ResponseDTO           Mapper / DTO
```

### Cấu trúc Package chuẩn (`src/main/java/com/Minh/backend/`):
- `config/` — Cấu hình hệ thống (`CorsConfig`, `JpaAuditingConfig`, Security config, Jackson...).
- `controller/` — Tiếp nhận HTTP Request, validate `@Valid` DTO, gọi `Service` interface, bọc kết quả bằng `ApiResponse<T>`.
- `service/` — Chứa **duy nhất các Java `interface`** định nghĩa contract nghiệp vụ.
- `service/impl/` — Chứa các class `@Service` implement interface tương ứng và toàn bộ business logic.
- `repository/` — Các `interface` kế thừa `JpaRepository<Entity, ID>`.
- `entity/` — Các JPA `@Entity` và `@MappedSuperclass` (`BaseEntity`).
- `dto/request/` — DTO nhận dữ liệu đầu vào kèm Jakarta Validation annotations (`@NotBlank`, `@NotNull`, `@Size`, ...).
- `dto/response/` — DTO trả dữ liệu đầu ra (`ApiResponse`, `PageResponse`, domain ResponseDTO).
- `mapper/` — Chuyển đổi giữa `Entity` và `DTO` (MapStruct hoặc dedicated Mapper components).
- `exception/` — Custom exceptions (`BusinessException`, `ResourceNotFoundException`) và `GlobalExceptionHandler`.
- `util/` — Pure utility/helper classes (stateless).

---

## 2. Guardrails (Các Luật Cấm Nghiêm Ngặt)

1. **CẤM inject `Repository` trực tiếp vào `Controller`:**
   - `Controller` chỉ được phép gọi `Service` interface.
2. **CẤM inject `ServiceImpl` trực tiếp:**
   - `Controller` và các `ServiceImpl` khác **CHỈ ĐƯỢC** inject `Service` interface (ví dụ: `private final UserService userService;`, tuyệt đối không `private final UserServiceImpl userService;`).
3. **CẤM để lộ JPA `@Entity` ra khỏi tầng `Service`:**
   - `Service` interface và `Controller` **KHÔNG ĐƯỢC** nhận hoặc trả về `@Entity`. Mọi dữ liệu qua biên `Service <-> Controller` đều phải dùng `RequestDTO` và `ResponseDTO`.
4. **CẤM viết Business Logic trong `Controller`:**
   - `Controller` chỉ làm 3 việc: nhận/validate input (`@Valid`), gọi `Service`, và trả `ResponseEntity<ApiResponse<...>>`. Không viết `if/else` nghiệp vụ, tính toán, hay transaction ở `Controller`.
5. **BẮT BUỘC Constructor Injection (`@RequiredArgsConstructor`), CẤM `@Autowired` trên field:**
   - Mọi Spring bean (`Controller`, `ServiceImpl`, `Mapper`, ...) phải khai báo dependency dạng `private final` và dùng Lombok `@RequiredArgsConstructor` (hoặc constructor tường minh).
6. **CẤM dùng `@Data` trên JPA `@Entity`:**
   - Trên `@Entity` và `@MappedSuperclass`, chỉ dùng `@Getter` và `@Setter` (có thể kết hợp `@NoArgsConstructor`, `@AllArgsConstructor`, `@Builder`).
   - Lý do: `@Data` tự sinh `equals`/`hashCode`/`toString` gây lỗi vòng lặp vô hạn với quan hệ `@OneToMany`/`@ManyToOne` lazy loading và lỗi `HashSet`/Hibernate proxy.

---

## 3. Quy chuẩn API Response & Xử lý lỗi

- Mọi endpoint đều bắt đầu bằng `/api/v1/...`.
- Mọi endpoint trả về `ResponseEntity<ApiResponse<T>>` (kể cả `201 Created`, `200 OK`).
- Phân trang đầu vào dùng `PageRequestDTO`, đầu ra bọc trong `PageResponse<T>`.
- Không tự `try/catch` trả lỗi thủ công trong `Controller` — hãy ném `BusinessException` hoặc `ResourceNotFoundException` từ `ServiceImpl` để `GlobalExceptionHandler` xử lý tập trung thành `ApiResponse<Void>`.

---

## 4. Đồng bộ Contract với Frontend

- Mọi thay đổi về field của `RequestDTO` / `ResponseDTO` phải cập nhật ngay vào `docs/API_CONTRACT.md` và đối chiếu 1-1 với `frontend/src/types/`.
- Tên field JSON sử dụng `camelCase`. Kiểu thời gian chuẩn là `Instant` (serialize thành ISO-8601 UTC `string`).

---

## 5. Quy chuẩn Testing (Gen Code -> Gen Test & Regression Check)

Mọi thay đổi nghiệp vụ trong `backend/` **BẮT BUỘC** thực hiện theo vòng lặp **Gen Code -> Gen Test -> Full Regression Check**:

1. **Cấu trúc Test (`src/test/java/com/Minh/backend/`):**
   - `service/impl/*ServiceImplTest.java`: **Unit Test** dùng JUnit 5 + Mockito (`@ExtendWith(MockitoExtension.class)`), mock `Repository` / dependency, kiểm tra đủ happy path, edge cases, `BusinessException`, `ResourceNotFoundException`.
   - `controller/*ControllerTest.java`: **Integration / Controller Test** dùng `@SpringBootTest` + `@AutoConfigureMockMvc` (hoặc `@WebMvcTest` khi tách config JPA auditing), kiểm tra HTTP status, JSON schema `ApiResponse<T>`, `@Valid` validation (`400` + `errors`), và auth (`401`/`403` nếu có).
   - `mapper/` & `util/` (khi có logic chuyển đổi phức tạp): Viết unit test kiểm tra ánh xạ field đầy đủ.
2. **Chống Hồi Quy (Regression Gate):**
   - Sau khi viết/sửa code, **BẮT BUỘC** chạy toàn bộ test suite (`mvn test`), không chỉ chạy riêng 1 class test mới.
   - **CẤM** gắn `@Disabled` hoặc xóa/sửa lỏng assertion của test cũ để che giấu lỗi hồi quy.
   - Khi sửa logic cũ có chủ đích theo SDD đã duyệt, phải cập nhật test liên quan và xác nhận toàn bộ suite xanh.
