CREATE TABLE teacher_course (
    teacher_id BIGINT UNSIGNED NOT NULL,
    cno BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (teacher_id, cno),
    KEY ix_teacher_course_course (cno, teacher_id),
    CONSTRAINT fk_teaching_teacher FOREIGN KEY (teacher_id) REFERENCES teacher(teacher_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_teaching_course FOREIGN KEY (cno) REFERENCES course(cno) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE enrollment_window (
    window_id TINYINT UNSIGNED NOT NULL,
    opens_at DATETIME(6) NULL,
    closes_at DATETIME(6) NULL,
    PRIMARY KEY (window_id),
    CONSTRAINT ck_enrollment_window_singleton CHECK (window_id = 1),
    CONSTRAINT ck_enrollment_window_bounds CHECK (
        (opens_at IS NULL AND closes_at IS NULL)
        OR (opens_at IS NOT NULL AND closes_at IS NOT NULL AND opens_at < closes_at)
    )
) ENGINE=InnoDB;

INSERT INTO enrollment_window (window_id) VALUES (1);

CREATE TABLE enrollment_request (
    request_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    sno BIGINT UNSIGNED NOT NULL,
    cno BIGINT UNSIGNED NOT NULL,
    status VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    requested_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    decided_at DATETIME(6) NULL,
    pending_slot TINYINT UNSIGNED GENERATED ALWAYS AS (IF(status = 'PENDING', 1, NULL)) STORED,
    PRIMARY KEY (request_id),
    UNIQUE KEY uq_pending_request (sno, cno, pending_slot),
    KEY ix_enrollment_request_course (cno, status),
    CONSTRAINT ck_enrollment_request_status CHECK (
        (status = 'PENDING' AND decided_at IS NULL)
        OR (status IN ('APPROVED', 'REJECTED') AND decided_at IS NOT NULL)
    ),
    CONSTRAINT fk_request_student FOREIGN KEY (sno) REFERENCES student(sno) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_request_course FOREIGN KEY (cno) REFERENCES course(cno) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB;

-- Preserve previously assigned teacher/class IDs as historical references.
-- These IDs confer no access and must not block deletions in the current model.
ALTER TABLE teacher_class DROP FOREIGN KEY fk_tc_teacher, DROP FOREIGN KEY fk_tc_class;
