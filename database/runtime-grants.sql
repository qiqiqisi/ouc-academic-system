GRANT SELECT, INSERT, UPDATE ON ouc_academic.sys_account TO 'ouc_app'@'localhost';
GRANT SELECT ON ouc_academic.sys_role TO 'ouc_app'@'localhost';
-- MySQL FOR UPDATE needs a write/locking privilege. Only non-security metadata
-- is writable; role_code, role_id and role_name remain protected.
GRANT UPDATE (description) ON ouc_academic.sys_role TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, DELETE ON ouc_academic.sys_account_role TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT ON ouc_academic.sys_audit_log TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.student TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.teacher TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.academic_class TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.course TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.teacher_class TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.sc TO 'ouc_app'@'localhost';
