ALTER TABLE student ADD COLUMN hometown VARCHAR(80) NULL, ADD COLUMN honors VARCHAR(2000) NULL,
    ADD COLUMN photo MEDIUMBLOB NULL;
ALTER TABLE teacher ADD COLUMN hometown VARCHAR(80) NULL, ADD COLUMN honors VARCHAR(2000) NULL,
    ADD COLUMN photo MEDIUMBLOB NULL;

CREATE TABLE profile_request (
    request_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    account_id BIGINT UNSIGNED NOT NULL,
    sno BIGINT UNSIGNED NULL,
    teacher_id BIGINT UNSIGNED NULL,
    previous_name VARCHAR(50) NOT NULL,
    proposed_name VARCHAR(50) NOT NULL,
    previous_sex TINYINT UNSIGNED NULL,
    previous_age TINYINT UNSIGNED NULL,
    proposed_sex TINYINT UNSIGNED NULL,
    proposed_age TINYINT UNSIGNED NULL,
    hometown VARCHAR(80) NULL,
    honors VARCHAR(2000) NULL,
    photo_action VARCHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    photo MEDIUMBLOB NULL,
    status VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    review_note VARCHAR(500) NULL,
    submitted_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reviewed_at DATETIME(6) NULL,
    pending_slot TINYINT UNSIGNED GENERATED ALWAYS AS (IF(status='PENDING',1,NULL)) STORED,
    UNIQUE KEY uq_profile_pending (account_id,pending_slot),
    KEY ix_profile_review_queue (status,request_id),
    CONSTRAINT fk_profile_request_account FOREIGN KEY (account_id) REFERENCES sys_account(account_id),
    CONSTRAINT fk_profile_request_student FOREIGN KEY (sno) REFERENCES student(sno),
    CONSTRAINT fk_profile_request_teacher FOREIGN KEY (teacher_id) REFERENCES teacher(teacher_id),
    CONSTRAINT ck_profile_request_subject CHECK ((sno IS NULL) <> (teacher_id IS NULL)),
    CONSTRAINT ck_profile_request_academics CHECK (
        (sno IS NULL AND previous_sex IS NULL AND previous_age IS NULL AND proposed_sex IS NULL AND proposed_age IS NULL)
        OR (sno IS NOT NULL AND previous_sex IS NOT NULL AND proposed_sex IS NOT NULL
            AND previous_age IS NOT NULL AND proposed_age IS NOT NULL
            AND previous_sex IN (0,1) AND proposed_sex IN (0,1) AND previous_age<=120 AND proposed_age<=120)
    ),
    CONSTRAINT ck_profile_request_photo CHECK (photo_action IN ('KEEP','REMOVE','REPLACE')
        AND (photo IS NULL OR photo_action='REPLACE')
        AND (status<>'PENDING' OR photo_action<>'REPLACE' OR photo IS NOT NULL)),
    CONSTRAINT ck_profile_request_review CHECK ((status='PENDING' AND reviewed_at IS NULL)
        OR (status IN ('APPROVED','REJECTED') AND reviewed_at IS NOT NULL))
) ENGINE=InnoDB;

CREATE TABLE campus_notice (
    notice_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    category VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(120) NOT NULL,
    body VARCHAR(6000) NOT NULL,
    published_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    visible BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT ck_notice_category CHECK (category IN ('NOTICE','ENROLLMENT','SPORTS','PUBLIC','AWARD')),
    CONSTRAINT ck_notice_text CHECK (CHAR_LENGTH(TRIM(title))>0 AND CHAR_LENGTH(TRIM(body))>0),
    KEY ix_notice_feed (visible,notice_id)
) ENGINE=InnoDB;

CREATE TABLE award_round (
    round_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    term_id BIGINT UNSIGNED NOT NULL,
    category VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(120) NOT NULL,
    description VARCHAR(3000) NOT NULL,
    opens_at DATETIME(6) NOT NULL,
    closes_at DATETIME(6) NOT NULL,
    closed BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE KEY uq_award_round (term_id,title),
    CONSTRAINT fk_award_term FOREIGN KEY (term_id) REFERENCES academic_term(term_id),
    CONSTRAINT ck_award_category CHECK (category IN ('SCHOLARSHIP','AID','HONOR')),
    CONSTRAINT ck_award_window CHECK (opens_at<closes_at)
) ENGINE=InnoDB;

CREATE TABLE award_application (
    application_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    round_id BIGINT UNSIGNED NOT NULL,
    sno BIGINT UNSIGNED NOT NULL,
    hometown_snapshot VARCHAR(80) NULL,
    honors_snapshot VARCHAR(2000) NULL,
    statement VARCHAR(2000) NOT NULL,
    status VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    review_note VARCHAR(500) NULL,
    submitted_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reviewed_at DATETIME(6) NULL,
    UNIQUE KEY uq_award_application (round_id,sno),
    KEY ix_award_review_queue (status,application_id),
    CONSTRAINT fk_application_round FOREIGN KEY (round_id) REFERENCES award_round(round_id),
    CONSTRAINT fk_application_student FOREIGN KEY (sno) REFERENCES student(sno),
    CONSTRAINT ck_award_review CHECK ((status='PENDING' AND reviewed_at IS NULL)
        OR (status IN ('APPROVED','REJECTED') AND reviewed_at IS NOT NULL))
) ENGINE=InnoDB;
