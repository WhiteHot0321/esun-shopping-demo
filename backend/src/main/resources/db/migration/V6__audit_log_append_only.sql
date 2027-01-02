-- Task 119: the audit log is append-only in the database too. The runtime user (esun_app) has neither TRIGGER nor DROP, so it
-- can neither remove these triggers nor TRUNCATE the table. Legacy initdb equivalent: backend/DB/20_audit_log_append_only.sql.
-- DROP IF EXISTS: the script may already have been run by hand on a database that Flyway later takes over.
-- Error 1142 / SQLSTATE 42000 on purpose: 1644 / 45000 is what sp_decrease_stock raises for "out of stock".
DROP TRIGGER IF EXISTS audit_log_no_update;
CREATE TRIGGER audit_log_no_update BEFORE UPDATE ON audit_log FOR EACH ROW
    SIGNAL SQLSTATE '42000' SET MYSQL_ERRNO = 1142, MESSAGE_TEXT = 'audit_log is append-only: UPDATE is not allowed';

DROP TRIGGER IF EXISTS audit_log_no_delete;
CREATE TRIGGER audit_log_no_delete BEFORE DELETE ON audit_log FOR EACH ROW
    SIGNAL SQLSTATE '42000' SET MYSQL_ERRNO = 1142, MESSAGE_TEXT = 'audit_log is append-only: DELETE is not allowed';
