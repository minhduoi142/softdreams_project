package com.Minh.backend.controller;

import com.Minh.backend.dto.request.CheckoutPayRequest;
import com.Minh.backend.dto.request.CreatePackageOrderRequest;
import com.Minh.backend.dto.response.ApiResponse;
import com.Minh.backend.dto.response.CheckoutPayResponse;
import com.Minh.backend.dto.response.EasyBooksPackageResponse;
import com.Minh.backend.dto.response.InvoiceResponse;
import com.Minh.backend.service.CheckoutService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * API Cổng khách hàng EasyBooks: xem danh mục gói phần mềm, đặt mua gói và thanh toán qua Mock Webhook Gateway.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
@RequiredArgsConstructor
@Tag(name = "EasyBooks Checkout", description = "EasyBooks service packages, customer order creation & mock webhook payment")
public class CheckoutController {

    private final CheckoutService checkoutService;

    @GetMapping("/packages")
    @Operation(summary = "Lấy danh mục các gói phần mềm kế toán EasyBooks")
    public ResponseEntity<ApiResponse<List<EasyBooksPackageResponse>>> getPackages() {
        List<EasyBooksPackageResponse> packages = checkoutService.getPackages();
        return ResponseEntity.ok(ApiResponse.ok(packages, "EasyBooks packages retrieved successfully"));
    }

    @PostMapping("/checkout/orders")
    @Operation(summary = "Khách hàng chọn gói EasyBooks để tạo hóa đơn thanh toán")
    public ResponseEntity<ApiResponse<InvoiceResponse>> createOrder(
            @Valid @RequestBody CreatePackageOrderRequest request,
            Authentication authentication
    ) {
        InvoiceResponse created = checkoutService.createPackageOrder(authentication.getName(), request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.created(created, "EasyBooks order created successfully"));
    }

    @PostMapping("/checkout/orders/{id}/pay")
    @Operation(summary = "Kích hoạt Mock Payment Gateway ký HMAC-SHA256 và bắn Webhook về hệ thống")
    public ResponseEntity<ApiResponse<CheckoutPayResponse>> payOrder(
            @PathVariable("id") Long id,
            @Valid @RequestBody CheckoutPayRequest request,
            Authentication authentication
    ) {
        boolean isAdmin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        CheckoutPayResponse response = checkoutService.payOrder(
                authentication.getName(),
                isAdmin,
                id,
                request
        );
        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(ApiResponse.<CheckoutPayResponse>builder()
                        .status(HttpStatus.ACCEPTED.value())
                        .message(response.getMessage())
                        .data(response)
                        .build());
    }
}
