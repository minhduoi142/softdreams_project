package com.Minh.backend.service.impl;

import com.Minh.backend.dto.request.CreateInvoiceRequest;
import com.Minh.backend.dto.request.PageRequestDTO;
import com.Minh.backend.dto.response.InvoiceResponse;
import com.Minh.backend.dto.response.PageResponse;
import com.Minh.backend.dto.response.PaymentTransactionResponse;
import com.Minh.backend.entity.Invoice;
import com.Minh.backend.entity.User;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.ResourceNotFoundException;
import com.Minh.backend.mapper.InvoiceMapper;
import com.Minh.backend.mapper.PaymentTransactionMapper;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.PaymentTransactionRepository;
import com.Minh.backend.repository.UserRepository;
import com.Minh.backend.service.InvoiceService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Service quản lý hóa đơn mẫu: khởi tạo (UNPAID), truy vấn danh sách (phân tách USER/ADMIN chống IDOR),
 * xem sổ cái payment_transactions và hủy hóa đơn.
 */
@Service
@RequiredArgsConstructor
public class InvoiceServiceImpl implements InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final UserRepository userRepository;
    private final InvoiceMapper invoiceMapper;
    private final PaymentTransactionMapper paymentTransactionMapper;

    /**
     * Tạo mới hóa đơn mẫu (Admin) với số tiền đã trả ban đầu = 0.00; ném BusinessException (400) nếu trùng invoiceCode.
     */
    @Override
    @Transactional
    public InvoiceResponse createInvoice(CreateInvoiceRequest request) {
        String normalizedCode = request.getInvoiceCode().trim();
        if (invoiceRepository.existsByInvoiceCode(normalizedCode)) {
            throw new BusinessException(
                    "Invoice code already exists: " + normalizedCode,
                    HttpStatus.BAD_REQUEST
            );
        }

        Invoice invoice = Invoice.builder()
                .invoiceCode(normalizedCode)
                .customerName(request.getCustomerName().trim())
                .totalAmount(request.getTotalAmount().setScale(2, RoundingMode.HALF_UP))
                .paidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .overpaidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .status(InvoiceStatus.UNPAID)
                .build();

        Invoice saved = invoiceRepository.save(invoice);
        return invoiceMapper.toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<InvoiceResponse> getInvoices(
            InvoiceStatus status,
            PageRequestDTO pageRequest,
            String requesterUsername,
            boolean isAdmin
    ) {
        Page<Invoice> page;
        if (isAdmin) {
            page = (status != null)
                    ? invoiceRepository.findByStatus(status, pageRequest.toPageable())
                    : invoiceRepository.findAll(pageRequest.toPageable());
        } else {
            User owner = findUserOrThrow(requesterUsername);
            page = (status != null)
                    ? invoiceRepository.findByUserIdAndStatus(owner.getId(), status, pageRequest.toPageable())
                    : invoiceRepository.findByUserId(owner.getId(), pageRequest.toPageable());
        }

        List<InvoiceResponse> content = page.getContent().stream()
                .map(invoiceMapper::toResponse)
                .toList();

        return PageResponse.from(page, content);
    }

    /**
     * Lấy lịch sử các đợt gạch nợ (payment_transactions) của 1 hóa đơn theo thứ tự mới nhất trước.
     */
    @Override
    @Transactional(readOnly = true)
    public List<PaymentTransactionResponse> getInvoiceTransactions(
            Long invoiceId,
            String requesterUsername,
            boolean isAdmin
    ) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", "id", invoiceId));
        assertOwnerOrAdmin(invoice, requesterUsername, isAdmin);

        return paymentTransactionRepository.findByInvoiceIdOrderByCreatedAtDesc(invoiceId).stream()
                .map(paymentTransactionMapper::toResponse)
                .toList();
    }

    /**
     * Hủy hóa đơn đang ở trạng thái UNPAID -> CANCELLED (phục vụ demo webhook bắn vào hóa đơn đã hủy -> DEAD_LETTER).
     */
    @Override
    @Transactional
    public InvoiceResponse cancelInvoice(
            Long invoiceId,
            String requesterUsername,
            boolean isAdmin
    ) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", "id", invoiceId));
        assertOwnerOrAdmin(invoice, requesterUsername, isAdmin);

        if (invoice.getStatus() != InvoiceStatus.UNPAID) {
            throw new BusinessException(
                    "Only UNPAID invoices can be cancelled. Current status: " + invoice.getStatus(),
                    HttpStatus.BAD_REQUEST
            );
        }

        invoice.setStatus(InvoiceStatus.CANCELLED);
        Invoice saved = invoiceRepository.save(invoice);
        return invoiceMapper.toResponse(saved);
    }

    private User findUserOrThrow(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User", "username", username));
    }

    private void assertOwnerOrAdmin(Invoice invoice, String requesterUsername, boolean isAdmin) {
        if (isAdmin) {
            return;
        }
        User owner = invoice.getUser();
        if (owner == null || !owner.getUsername().equals(requesterUsername)) {
            throw new BusinessException("Forbidden: you do not own this invoice", HttpStatus.FORBIDDEN);
        }
    }
}
