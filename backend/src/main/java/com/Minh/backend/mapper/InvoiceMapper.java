package com.Minh.backend.mapper;

import com.Minh.backend.dto.response.InvoiceResponse;
import com.Minh.backend.entity.Invoice;
import org.springframework.stereotype.Component;

@Component
public class InvoiceMapper {

    public InvoiceResponse toResponse(Invoice invoice) {
        if (invoice == null) {
            return null;
        }
        return InvoiceResponse.builder()
                .id(invoice.getId())
                .invoiceCode(invoice.getInvoiceCode())
                .customerName(invoice.getCustomerName())
                .servicePackageCode(invoice.getServicePackageCode())
                .servicePackageName(invoice.getServicePackageName())
                .ownerUsername(invoice.getUser() != null ? invoice.getUser().getUsername() : null)
                .totalAmount(invoice.getTotalAmount())
                .paidAmount(invoice.getPaidAmount())
                .overpaidAmount(invoice.getOverpaidAmount())
                .status(invoice.getStatus())
                .version(invoice.getVersion())
                .createdAt(invoice.getCreatedAt())
                .updatedAt(invoice.getUpdatedAt())
                .build();
    }
}
