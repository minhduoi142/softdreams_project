package com.Minh.backend.repository;

import com.Minh.backend.entity.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    boolean existsByWebhookEventId(Long webhookEventId);

    List<PaymentTransaction> findByInvoiceIdOrderByCreatedAtDesc(Long invoiceId);
}
