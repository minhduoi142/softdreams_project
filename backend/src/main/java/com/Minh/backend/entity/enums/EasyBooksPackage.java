package com.Minh.backend.entity.enums;

import com.Minh.backend.exception.BusinessException;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.Arrays;

/**
 * Danh mục gói dịch vụ phần mềm kế toán EasyBooks (Softdreams) làm nguồn chuẩn giá cho Customer Checkout.
 */
@Getter
@RequiredArgsConstructor
public enum EasyBooksPackage {

    EASYBOOKS_HKD(
            "EASYBOOKS_HKD",
            "EasyBooks Hộ Kinh Doanh",
            "1 năm",
            new BigDecimal("500000.00"),
            "Phù hợp hộ kinh doanh cá thể theo Thông tư 88, xuất sổ sách & báo cáo thuế nhanh."
    ),
    EASYBOOKS_STARTER(
            "EASYBOOKS_STARTER",
            "EasyBooks Doanh Nghiệp Starter",
            "1 năm",
            new BigDecimal("1500000.00"),
            "Tối đa 300 chứng từ/năm, 2 tài khoản kế toán, kết nối hóa đơn điện tử EasyInvoice."
    ),
    EASYBOOKS_PRO(
            "EASYBOOKS_PRO",
            "EasyBooks Doanh Nghiệp Pro",
            "1 năm",
            new BigDecimal("3000000.00"),
            "Tối đa 3.000 chứng từ/năm, tự động hạch toán ngân hàng & đồng bộ thuế."
    ),
    EASYBOOKS_ENTERPRISE(
            "EASYBOOKS_ENTERPRISE",
            "EasyBooks Enterprise",
            "1 năm",
            new BigDecimal("6000000.00"),
            "Không giới hạn chứng từ, đa chi nhánh, phân quyền sâu & tích hợp API."
    );

    private final String code;
    private final String displayName;
    private final String billingCycle;
    private final BigDecimal price;
    private final String description;

    public static EasyBooksPackage fromCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new BusinessException("EasyBooks package code is required", HttpStatus.BAD_REQUEST);
        }
        String normalized = rawCode.trim().toUpperCase();
        return Arrays.stream(values())
                .filter(pkg -> pkg.code.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "Unsupported EasyBooks package code: " + rawCode,
                        HttpStatus.BAD_REQUEST
                ));
    }
}
