INSERT INTO sys_role (role_code,role_name,description) VALUES
('ADMIN','管理者','全局教务管理，必须完成密码与 TOTP 认证'),
('TEACHER','教师','仅查看本人负责班级'),
('STUDENT','学生','仅查看本人资料与课程成绩');
