package com.Minh.backend.repository;

import com.Minh.backend.entity.Invoice;
import com.Minh.backend.entity.enums.InvoiceStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    Optional<Invoice> findByInvoiceCode(String invoiceCode);

    @Query("SELECT i FROM Invoice i LEFT JOIN FETCH i.user WHERE i.id = :id")
    Optional<Invoice> findByIdWithUser(@Param("id") Long id);

    boolean existsByInvoiceCode(String invoiceCode);

    Page<Invoice> findByStatus(InvoiceStatus status, Pageable pageable);

    Page<Invoice> findByUserId(Long userId, Pageable pageable);

    Page<Invoice> findByUserIdAndStatus(Long userId, InvoiceStatus status, Pageable pageable);

    long countByStatus(InvoiceStatus status);

    @Query("SELECT COALESCE(SUM(i.paidAmount), 0) FROM Invoice i")
    BigDecimal sumPaidAmount();

    @Query("SELECT COALESCE(SUM(i.overpaidAmount), 0) FROM Invoice i")
    BigDecimal sumOverpaidAmount();
}
