package com.Minh.backend.controller;

import com.Minh.backend.dto.request.CreateInvoiceRequest;
import com.Minh.backend.dto.request.PageRequestDTO;
import com.Minh.backend.dto.response.ApiResponse;
import com.Minh.backend.dto.response.InvoiceResponse;
import com.Minh.backend.dto.response.PageResponse;
import com.Minh.backend.dto.response.PaymentTransactionResponse;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.service.InvoiceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * API quản lý hóa đơn mẫu (Admin), tra cứu hóa đơn (phân quyền USER/ADMIN),
 * lịch sử gạch nợ payment_transactions và hủy hóa đơn.
 */
@RestController
@RequestMapping("/api/v1/invoices")
@RequiredArgsConstructor
@Tag(name = "Invoices", description = "Create, inspect, cancel invoices and view payment transactions")
public class InvoiceController {

    private final InvoiceService invoiceService;

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a sample invoice (Admin only)")
    public ResponseEntity<ApiResponse<InvoiceResponse>> createInvoice(
            @Valid @RequestBody CreateInvoiceRequest request
    ) {
        InvoiceResponse created = invoiceService.createInvoice(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.created(created, "Invoice created successfully"));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @Operation(summary = "List invoices (Admin sees all; User sees own invoices)")
    public ResponseEntity<ApiResponse<PageResponse<InvoiceResponse>>> getInvoices(
            @RequestParam(value = "status", required = false) InvoiceStatus status,
            @Valid @ModelAttribute PageRequestDTO pageRequest,
            Authentication authentication
    ) {
        PageResponse<InvoiceResponse> page = invoiceService.getInvoices(
                status,
                pageRequest,
                authentication.getName(),
                hasRoleAdmin(authentication)
        );
        return ResponseEntity.ok(ApiResponse.ok(page, "Invoices retrieved successfully"));
    }

    @GetMapping("/{id}/transactions")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @Operation(summary = "List payment transactions settled for an invoice")
    public ResponseEntity<ApiResponse<List<PaymentTransactionResponse>>> getInvoiceTransactions(
            @PathVariable("id") Long id,
            Authentication authentication
    ) {
        List<PaymentTransactionResponse> transactions = invoiceService.getInvoiceTransactions(
                id,
                authentication.getName(),
                hasRoleAdmin(authentication)
        );
        return ResponseEntity.ok(ApiResponse.ok(transactions, "Invoice transactions retrieved successfully"));
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @Operation(summary = "Cancel an UNPAID invoice")
    public ResponseEntity<ApiResponse<InvoiceResponse>> cancelInvoice(
            @PathVariable("id") Long id,
            Authentication authentication
    ) {
        InvoiceResponse cancelled = invoiceService.cancelInvoice(
                id,
                authentication.getName(),
                hasRoleAdmin(authentication)
        );
        return ResponseEntity.ok(ApiResponse.ok(cancelled, "Invoice cancelled successfully"));
    }

    private boolean hasRoleAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
