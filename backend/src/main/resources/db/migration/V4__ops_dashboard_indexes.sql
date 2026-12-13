-- Task 096: indexes for the ops dashboard's pending-payment, refund-required and failed-today counts.
-- Additive only. Legacy initdb equivalent: backend/DB/18_ops_dashboard_indexes.sql.
ALTER TABLE shop_order
    ADD INDEX idx_shop_order_pay_status (pay_status, order_status);
ALTER TABLE payment
    ADD INDEX idx_payment_status_updated (status, updated_at);
