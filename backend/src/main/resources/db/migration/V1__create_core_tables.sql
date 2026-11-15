-- MySQL 9.1.0 / InnoDB. No credentials or demo accounts.
CREATE TABLE sys_account (
    account_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username VARCHAR(64) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL,
    password_hash VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'ACTIVE',
    profile_kind VARCHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'NONE',
    must_change_password BOOLEAN NOT NULL DEFAULT TRUE,
    totp_secret_encrypted VARBINARY(256) NULL,
    totp_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    totp_last_used_step BIGINT NULL,
    auth_version BIGINT UNSIGNED NOT NULL DEFAULT 0,
    failed_login_count SMALLINT UNSIGNED NOT NULL DEFAULT 0,
    locked_until DATETIME(6) NULL,
    last_login_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (account_id),
    CONSTRAINT uq_account_username UNIQUE (username),
    CONSTRAINT uq_account_profile UNIQUE (account_id, profile_kind),
    CONSTRAINT ck_account_username CHECK (REGEXP_LIKE(username, '^[a-z0-9][a-z0-9._-]{2,63}$', 'c')),
    CONSTRAINT ck_account_hash CHECK (password_hash LIKE '$argon2id$%'),
    CONSTRAINT ck_account_status CHECK (status IN ('ACTIVE','DISABLED')),
    CONSTRAINT ck_account_kind CHECK (profile_kind IN ('NONE','STUDENT','TEACHER')),
    CONSTRAINT ck_account_booleans CHECK (must_change_password IN (0,1) AND totp_enabled IN (0,1)),
    CONSTRAINT ck_account_totp CHECK (
        (totp_enabled = 0 AND totp_secret_encrypted IS NULL AND totp_last_used_step IS NULL)
        OR (totp_enabled = 1 AND totp_secret_encrypted IS NOT NULL
            AND OCTET_LENGTH(totp_secret_encrypted) >= 29)),
    CONSTRAINT ck_account_totp_step CHECK (totp_last_used_step IS NULL OR totp_last_used_step >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sys_role (
    role_id SMALLINT UNSIGNED NOT NULL AUTO_INCREMENT,
    role_code VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    role_name VARCHAR(50) NOT NULL,
    description VARCHAR(255) NULL,
    PRIMARY KEY (role_id),
    CONSTRAINT uq_role_code UNIQUE (role_code),
    CONSTRAINT ck_role_code CHECK (role_code IN ('ADMIN','TEACHER','STUDENT')),
    CONSTRAINT ck_role_name CHECK (CHAR_LENGTH(TRIM(role_name)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE academic_class (
    class_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    class_name VARCHAR(80) NOT NULL,
    enrollment_year SMALLINT UNSIGNED NOT NULL,
    PRIMARY KEY (class_id),
    CONSTRAINT uq_class_name_year UNIQUE (class_name, enrollment_year),
    CONSTRAINT ck_class_name CHECK (CHAR_LENGTH(TRIM(class_name)) > 0),
    CONSTRAINT ck_class_year CHECK (enrollment_year BETWEEN 1900 AND 2100)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE student (
    sno BIGINT UNSIGNED NOT NULL,
    sname VARCHAR(50) NOT NULL,
    ssex TINYINT UNSIGNED NOT NULL,
    sage TINYINT UNSIGNED NOT NULL,
    sdept VARCHAR(50) NOT NULL,
    class_id BIGINT UNSIGNED NOT NULL,
    account_id BIGINT UNSIGNED NOT NULL,
    profile_kind VARCHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'STUDENT',
    PRIMARY KEY (sno),
    CONSTRAINT uq_student_account UNIQUE (account_id),
    INDEX ix_student_profile (account_id, profile_kind),
    INDEX ix_student_class (class_id),
    INDEX ix_student_dept (sdept),
    CONSTRAINT ck_student_sno CHECK (sno BETWEEN 100000000 AND 999999999),
    CONSTRAINT ck_student_sex CHECK (ssex IN (0,1)),
    CONSTRAINT ck_student_age CHECK (sage BETWEEN 0 AND 120),
    CONSTRAINT ck_student_name CHECK (CHAR_LENGTH(TRIM(sname)) > 0),
    CONSTRAINT ck_student_dept CHECK (CHAR_LENGTH(TRIM(sdept)) > 0),
    CONSTRAINT ck_student_kind CHECK (profile_kind = 'STUDENT'),
    CONSTRAINT fk_student_class FOREIGN KEY (class_id) REFERENCES academic_class(class_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_student_account FOREIGN KEY (account_id, profile_kind) REFERENCES sys_account(account_id, profile_kind) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE teacher (
    teacher_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    tname VARCHAR(50) NOT NULL,
    tdept VARCHAR(50) NOT NULL,
    account_id BIGINT UNSIGNED NOT NULL,
    profile_kind VARCHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'TEACHER',
    PRIMARY KEY (teacher_id),
    CONSTRAINT uq_teacher_account UNIQUE (account_id),
    INDEX ix_teacher_profile (account_id, profile_kind),
    CONSTRAINT ck_teacher_name CHECK (CHAR_LENGTH(TRIM(tname)) > 0),
    CONSTRAINT ck_teacher_dept CHECK (CHAR_LENGTH(TRIM(tdept)) > 0),
    CONSTRAINT ck_teacher_kind CHECK (profile_kind = 'TEACHER'),
    CONSTRAINT fk_teacher_account FOREIGN KEY (account_id, profile_kind) REFERENCES sys_account(account_id, profile_kind) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE course (
    cno BIGINT UNSIGNED NOT NULL,
    cname VARCHAR(100) NOT NULL,
    cpno BIGINT UNSIGNED NULL,
    ccredit DECIMAL(3,1) NOT NULL,
    PRIMARY KEY (cno),
    INDEX ix_course_prerequisite (cpno),
    CONSTRAINT ck_course_cno CHECK (cno BETWEEN 100000000 AND 999999999),
    CONSTRAINT ck_course_name CHECK (CHAR_LENGTH(TRIM(cname)) > 0),
    CONSTRAINT ck_course_credit CHECK (ccredit > 0),
    CONSTRAINT ck_course_not_self CHECK (cpno IS NULL OR cpno <> cno),
    CONSTRAINT fk_course_prerequisite FOREIGN KEY (cpno) REFERENCES course(cno) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sc (
    sno BIGINT UNSIGNED NOT NULL,
    cno BIGINT UNSIGNED NOT NULL,
    grade DECIMAL(5,2) NULL,
    PRIMARY KEY (sno,cno),
    INDEX ix_sc_course (cno),
    CONSTRAINT ck_sc_grade CHECK (grade IS NULL OR grade BETWEEN 0 AND 100),
    CONSTRAINT fk_sc_student FOREIGN KEY (sno) REFERENCES student(sno) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_sc_course FOREIGN KEY (cno) REFERENCES course(cno) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE teacher_class (
    teacher_id BIGINT UNSIGNED NOT NULL,
    class_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (teacher_id,class_id),
    INDEX ix_teacher_class_class (class_id),
    CONSTRAINT fk_tc_teacher FOREIGN KEY (teacher_id) REFERENCES teacher(teacher_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tc_class FOREIGN KEY (class_id) REFERENCES academic_class(class_id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sys_account_role (
    account_id BIGINT UNSIGNED NOT NULL,
    role_id SMALLINT UNSIGNED NOT NULL,
    PRIMARY KEY (account_id,role_id),
    INDEX ix_account_role_role (role_id),
    CONSTRAINT fk_ar_account FOREIGN KEY (account_id) REFERENCES sys_account(account_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_ar_role FOREIGN KEY (role_id) REFERENCES sys_role(role_id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sys_audit_log (
    audit_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    actor_account_id BIGINT UNSIGNED NULL,
    action VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_type VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin NULL,
    target_id VARCHAR(100) NULL,
    outcome VARCHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    detail_json JSON NULL,
    client_ip VARCHAR(45) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (audit_id),
    INDEX ix_audit_created (created_at),
    INDEX ix_audit_actor (actor_account_id),
    CONSTRAINT ck_audit_action CHECK (CHAR_LENGTH(TRIM(action)) > 0),
    CONSTRAINT ck_audit_outcome CHECK (outcome IN ('SUCCESS','FAILURE')),
    CONSTRAINT fk_audit_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account(account_id) ON DELETE SET NULL ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
