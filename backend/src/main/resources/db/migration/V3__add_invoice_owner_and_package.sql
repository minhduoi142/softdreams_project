ALTER TABLE invoices
    ADD COLUMN user_id              BIGINT       NULL AFTER customer_name,
    ADD COLUMN service_package_code VARCHAR(64)  NULL AFTER user_id,
    ADD COLUMN service_package_name VARCHAR(150) NULL AFTER service_package_code,
    ADD CONSTRAINT fk_invoices_user FOREIGN KEY (user_id) REFERENCES users (id),
    ADD INDEX idx_invoices_user_id (user_id);
