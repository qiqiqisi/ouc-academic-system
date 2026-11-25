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
REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON ouc_academic.teacher_class FROM 'ouc_app'@'localhost';
REVOKE IF EXISTS SELECT, INSERT, DELETE ON ouc_academic.teacher_course FROM 'ouc_app'@'localhost';
REVOKE IF EXISTS SELECT, UPDATE (opens_at, closes_at) ON ouc_academic.enrollment_window FROM 'ouc_app'@'localhost';
REVOKE IF EXISTS SELECT, INSERT, UPDATE (status, decided_at) ON ouc_academic.enrollment_request FROM 'ouc_app'@'localhost';
REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON ouc_academic.sc FROM 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.department TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, DELETE ON ouc_academic.course_department TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE (name, starts_on, ends_on, opens_at, closes_at) ON ouc_academic.academic_term TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE (section), DELETE ON ouc_academic.course_offering TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, DELETE ON ouc_academic.offering_teacher TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, DELETE ON ouc_academic.teaching_slot TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE (grade), DELETE ON ouc_academic.section_enrollment TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE (status, decided_at) ON ouc_academic.section_request TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE (status, review_note, reviewed_at, photo) ON ouc_academic.profile_request TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE ON ouc_academic.campus_notice TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE ON ouc_academic.award_round TO 'ouc_app'@'localhost';
GRANT SELECT, INSERT, UPDATE (status, review_note, reviewed_at) ON ouc_academic.award_application TO 'ouc_app'@'localhost';
