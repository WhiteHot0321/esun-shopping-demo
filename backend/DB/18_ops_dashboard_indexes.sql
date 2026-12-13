USE esun_shop;

-- Task 096: indexes for the ops dashboard's pending-payment, refund-required and failed-today counts.
-- Idempotent like 16_member_admin.sql. Flyway/prod equivalent: db/migration/V4__ops_dashboard_indexes.sql.
-- Kept out of 01_schema.sql and 13_payment.sql on purpose: 01..15 are the Flyway V1 baseline, whose fingerprint
-- (FlywayAdoptionConfiguration) includes indexes.
SET @add_pay_status_idx = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE shop_order ADD INDEX idx_shop_order_pay_status (pay_status, order_status)',
        'SELECT 1')
    FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'shop_order' AND index_name = 'idx_shop_order_pay_status'
);
PREPARE add_pay_status_idx_statement FROM @add_pay_status_idx;
EXECUTE add_pay_status_idx_statement;
DEALLOCATE PREPARE add_pay_status_idx_statement;

SET @add_payment_status_idx = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE payment ADD INDEX idx_payment_status_updated (status, updated_at)',
        'SELECT 1')
    FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND index_name = 'idx_payment_status_updated'
);
PREPARE add_payment_status_idx_statement FROM @add_payment_status_idx;
EXECUTE add_payment_status_idx_statement;
DEALLOCATE PREPARE add_payment_status_idx_statement;
