USE esun_shop;

-- Task 119: the audit log is append-only in the database too, not only by the absence of an update method in the code.
-- Idempotent. Flyway/prod equivalent: db/migration/V6__audit_log_append_only.sql. Needs the TRIGGER privilege (root); the
-- runtime user esun_app has neither TRIGGER nor DROP, so it can neither remove the triggers nor TRUNCATE the table.
-- Error 1142 / SQLSTATE 42000 ("command denied") on purpose: 1644 / 45000 is what sp_decrease_stock raises for "out of stock".
DROP TRIGGER IF EXISTS audit_log_no_update;
CREATE TRIGGER audit_log_no_update BEFORE UPDATE ON audit_log FOR EACH ROW
    SIGNAL SQLSTATE '42000' SET MYSQL_ERRNO = 1142, MESSAGE_TEXT = 'audit_log is append-only: UPDATE is not allowed';

DROP TRIGGER IF EXISTS audit_log_no_delete;
CREATE TRIGGER audit_log_no_delete BEFORE DELETE ON audit_log FOR EACH ROW
    SIGNAL SQLSTATE '42000' SET MYSQL_ERRNO = 1142, MESSAGE_TEXT = 'audit_log is append-only: DELETE is not allowed';
