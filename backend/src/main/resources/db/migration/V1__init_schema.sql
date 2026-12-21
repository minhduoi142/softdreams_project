CREATE TABLE invoices (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    invoice_code    VARCHAR(64)     NOT NULL,
    customer_name   VARCHAR(150)    NOT NULL,
    total_amount    DECIMAL(18, 2)  NOT NULL,
    paid_amount     DECIMAL(18, 2)  NOT NULL DEFAULT 0.00,
    overpaid_amount DECIMAL(18, 2)  NOT NULL DEFAULT 0.00,
    status          VARCHAR(20)     NOT NULL DEFAULT 'UNPAID',
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      DATETIME(6)     NOT NULL,
    updated_at      DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_invoices_invoice_code UNIQUE (invoice_code),
    INDEX idx_invoices_status_created (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE webhook_events (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    provider        VARCHAR(32)     NOT NULL,
    event_id        VARCHAR(128)    NOT NULL,
    raw_payload     JSON            NOT NULL,
    signature       VARCHAR(256)    NOT NULL,
    event_timestamp BIGINT          NOT NULL,
    status          VARCHAR(20)     NOT NULL DEFAULT 'PENDING',
    retry_count     INT             NOT NULL DEFAULT 0,
    error_message   TEXT            NULL,
    job_id          VARCHAR(64)     NULL,
    processed_at    DATETIME(6)     NULL,
    created_at      DATETIME(6)     NOT NULL,
    updated_at      DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_webhook_provider_event UNIQUE (provider, event_id),
    INDEX idx_webhook_status_created (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE payment_transactions (
    id               BIGINT          NOT NULL AUTO_INCREMENT,
    invoice_id       BIGINT          NOT NULL,
    webhook_event_id BIGINT          NOT NULL,
    provider         VARCHAR(32)     NOT NULL,
    external_tx_ref  VARCHAR(128)    NULL,
    amount           DECIMAL(18, 2)  NOT NULL,
    balance_after    DECIMAL(18, 2)  NOT NULL,
    created_at       DATETIME(6)     NOT NULL,
    updated_at       DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_tx_webhook_event UNIQUE (webhook_event_id),
    CONSTRAINT fk_tx_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_tx_webhook_event FOREIGN KEY (webhook_event_id) REFERENCES webhook_events (id),
    INDEX idx_tx_invoice_created (invoice_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
