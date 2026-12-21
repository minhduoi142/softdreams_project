Hãy refactor phần truy vấn danh sách động của API `GET /api/v1/admin/webhooks` trong `backend/` từ Spring Data JPA `@Query` / derived query sang pattern **Custom Repository + EntityManager** theo chuẩn dự án doanh nghiệp, đồng thời tuân thủ nghiêm ngặt `backend/AGENT_RULES.md`:

### Yêu cầu triển khai:
1. **Tạo cặp Custom Repository:**
   - `repository/WebhookEventRepositoryCustom.java`: Khai báo hàm `Page<WebhookEvent> searchDynamic(WebhookFilterRequest filter, Pageable pageable);` (tạo DTO `WebhookFilterRequest` gồm các trường tùy chọn: `status`, `provider`, `eventId`, `fromDate`, `toDate` nếu chưa có).
   - `repository/impl/WebhookEventRepositoryCustomImpl.java`:
     - Inject `EntityManager` bằng `@PersistenceContext`.
     - Tự ghép chuỗi **JPQL động** (`StringBuilder` + `Map<String, Object>`) cho các điều kiện khác `null` / không rỗng để tận dụng tối đa Index của MySQL (tuyệt đối KHÔNG dùng cú pháp `:param IS NULL OR ...`).
     - Bind tham số an toàn bằng `setParameter` chống SQL Injection.
     - Tách riêng `countQuery` (lấy tổng số bản ghi) và `dataQuery` (áp dụng `setFirstResult`, `setMaxResults`, `ORDER BY w.createdAt DESC`).
     - Trả về `new PageImpl<>(content, pageable, total)`.
2. **Cập nhật `WebhookEventRepository.java`:**
   - Kế thừa thêm `WebhookEventRepositoryCustom` (`extends JpaRepository<WebhookEvent, Long>, WebhookEventRepositoryCustom`).
   - Giữ nguyên các hàm CRUD cơ bản (`findById`, `save`, `existsBy...`).
3. **Cập nhật tầng Service (`WebhookAdminServiceImpl.java`):**
   - Gọi `webhookEventRepository.searchDynamic(filter, pageable)` thay cho cách query cũ.
   - Đảm bảo không để lộ JPA `@Entity` ra khỏi tầng Service (map sang `WebhookEventResponse`).
4. **Cập nhật tài liệu & kiểm thử:**
   - Cập nhật ngắn gọn vào `docs/API_CONTRACT.md` nếu có bổ sung filter params (`eventId`, `fromDate`, `toDate`).
   - Viết/cập nhật unit hoặc integration test cho các case lọc động (không truyền filter, lọc theo `status`, lọc theo `provider` + `eventId`, phân trang).
   - Chạy `mvn test` để đảm bảo toàn bộ test cũ + mới đều pass.