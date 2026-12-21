    package com.Minh.backend.repository.impl;

import com.Minh.backend.dto.request.WebhookFilterRequest;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.repository.WebhookEventRepositoryCustom;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Triển khai truy vấn JPQL động bằng EntityManager cho webhook_events:
 * - Chỉ ghép điều kiện khi tham số khác null / không rỗng để tận dụng tối đa Index MySQL.
 * - Bind tham số qua TypedQuery.setParameter() chống SQL Injection.
 * - Tách riêng countQuery và dataQuery kèm whitelist ORDER BY an toàn.
 */
public class WebhookEventRepositoryCustomImpl implements WebhookEventRepositoryCustom {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "createdAt",
            "updatedAt",
            "status",
            "provider",
            "eventId",
            "retryCount",
            "processedAt"
    );

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Page<WebhookEvent> searchDynamic(WebhookFilterRequest filter, Pageable pageable) {
        StringBuilder whereClause = new StringBuilder(" WHERE 1=1");
        Map<String, Object> params = new LinkedHashMap<>();

        if (filter != null) {
            if (filter.getStatus() != null) {
                whereClause.append(" AND w.status = :status");
                params.put("status", filter.getStatus());
            }
            if (filter.getProvider() != null) {
                whereClause.append(" AND w.provider = :provider");
                params.put("provider", filter.getProvider());
            }
            if (StringUtils.hasText(filter.getEventId())) {
                whereClause.append(" AND w.eventId = :eventId");
                params.put("eventId", filter.getEventId().trim());
            }
            if (filter.getFromDate() != null) {
                whereClause.append(" AND w.createdAt >= :fromDate");
                params.put("fromDate", filter.getFromDate());
            }
            if (filter.getToDate() != null) {
                whereClause.append(" AND w.createdAt <= :toDate");
                params.put("toDate", filter.getToDate());
            }
        }

        // Bước 1: Thực thi countQuery lấy tổng số bản ghi khớp bộ lọc
        String countJpql = "SELECT COUNT(w.id) FROM WebhookEvent w" + whereClause;
        TypedQuery<Long> countQuery = entityManager.createQuery(countJpql, Long.class);
        bindParameters(countQuery, params);
        long total = countQuery.getSingleResult();

        if (total == 0L) {
            return new PageImpl<>(Collections.emptyList(), pageable, 0L);
        }

        // Bước 2: Thực thi dataQuery với ORDER BY đã whitelist và phân trang
        String orderByClause = buildOrderByClause(pageable);
        String dataJpql = "SELECT w FROM WebhookEvent w" + whereClause + orderByClause;
        TypedQuery<WebhookEvent> dataQuery = entityManager.createQuery(dataJpql, WebhookEvent.class);
        bindParameters(dataQuery, params);
        dataQuery.setFirstResult((int) pageable.getOffset());
        dataQuery.setMaxResults(pageable.getPageSize());

        List<WebhookEvent> content = dataQuery.getResultList();
        return new PageImpl<>(content, pageable, total);
    }

    private void bindParameters(TypedQuery<?> query, Map<String, Object> params) {
        params.forEach(query::setParameter);
    }

    private String buildOrderByClause(Pageable pageable) {
        if (pageable == null || pageable.getSort().isUnsorted()) {
            return " ORDER BY w.createdAt DESC";
        }

        StringBuilder orderBy = new StringBuilder();
        for (Sort.Order order : pageable.getSort()) {
            String property = order.getProperty();
            if (ALLOWED_SORT_FIELDS.contains(property)) {
                if (orderBy.isEmpty()) {
                    orderBy.append(" ORDER BY ");
                } else {
                    orderBy.append(", ");
                }
                orderBy.append("w.")
                        .append(property)
                        .append(order.isAscending() ? " ASC" : " DESC");
            }
        }

        return orderBy.isEmpty() ? " ORDER BY w.createdAt DESC" : orderBy.toString();
    }
}
