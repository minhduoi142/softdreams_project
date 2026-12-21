package com.Minh.backend.service;

import com.Minh.backend.dto.request.CreateInvoiceRequest;
import com.Minh.backend.dto.request.PageRequestDTO;
import com.Minh.backend.dto.response.InvoiceResponse;
import com.Minh.backend.dto.response.PageResponse;
import com.Minh.backend.dto.response.PaymentTransactionResponse;
import com.Minh.backend.entity.enums.InvoiceStatus;

import java.util.List;

public interface InvoiceService {

    InvoiceResponse createInvoice(CreateInvoiceRequest request);

    PageResponse<InvoiceResponse> getInvoices(
            InvoiceStatus status,
            PageRequestDTO pageRequest,
            String requesterUsername,
            boolean isAdmin
    );

    List<PaymentTransactionResponse> getInvoiceTransactions(
            Long invoiceId,
            String requesterUsername,
            boolean isAdmin
    );

    InvoiceResponse cancelInvoice(
            Long invoiceId,
            String requesterUsername,
            boolean isAdmin
    );
}
