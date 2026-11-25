CREATE TABLE department (
    department_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,
    CONSTRAINT ck_department_name CHECK (CHAR_LENGTH(TRIM(name)) > 0)
) ENGINE=InnoDB;

INSERT INTO department(name) VALUES ('计算机学院'),('生物学院');
INSERT INTO department(name)
SELECT name FROM (
    SELECT TRIM(sdept) name FROM student UNION SELECT TRIM(tdept) FROM teacher
) legacy WHERE NOT EXISTS (SELECT 1 FROM department d WHERE d.name=legacy.name);
INSERT INTO department(name)
SELECT '待归属学院' FROM DUAL
WHERE EXISTS (SELECT 1 FROM academic_class c WHERE NOT EXISTS (SELECT 1 FROM student s WHERE s.class_id=c.class_id))
  AND NOT EXISTS (SELECT 1 FROM department WHERE name='待归属学院');

ALTER TABLE academic_class ADD COLUMN department_id BIGINT UNSIGNED NULL;
UPDATE academic_class c
SET department_id=COALESCE(
    (SELECT MIN(d.department_id) FROM student s JOIN department d ON d.name=TRIM(s.sdept) WHERE s.class_id=c.class_id),
    (SELECT department_id FROM department WHERE name='待归属学院')
);
ALTER TABLE academic_class MODIFY department_id BIGINT UNSIGNED NOT NULL,
    DROP INDEX uq_class_name_year,
    ADD UNIQUE KEY uq_class_department_name_year(department_id,class_name,enrollment_year),
    ADD CONSTRAINT fk_class_department FOREIGN KEY (department_id) REFERENCES department(department_id);

-- Split a legacy class by department only when its students actually disagree.
INSERT INTO academic_class(class_name,enrollment_year,department_id)
SELECT DISTINCT c.class_name,c.enrollment_year,d.department_id
FROM student s JOIN academic_class c USING(class_id) JOIN department d ON d.name=TRIM(s.sdept)
WHERE d.department_id<>c.department_id;

UPDATE student s JOIN academic_class old_class ON old_class.class_id=s.class_id
JOIN department d ON d.name=TRIM(s.sdept)
JOIN academic_class new_class ON new_class.department_id=d.department_id
    AND new_class.class_name=old_class.class_name AND new_class.enrollment_year=old_class.enrollment_year
SET s.class_id=new_class.class_id WHERE s.class_id<>new_class.class_id;
ALTER TABLE student DROP CHECK ck_student_dept, DROP COLUMN sdept;

ALTER TABLE teacher ADD COLUMN department_id BIGINT UNSIGNED NULL;
UPDATE teacher t JOIN department d ON d.name=TRIM(t.tdept) SET t.department_id=d.department_id;
ALTER TABLE teacher MODIFY department_id BIGINT UNSIGNED NOT NULL,
    ADD CONSTRAINT fk_teacher_department FOREIGN KEY (department_id) REFERENCES department(department_id),
    DROP CHECK ck_teacher_dept, DROP COLUMN tdept;

CREATE TABLE academic_term (
    term_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,
    starts_on DATE NULL,
    ends_on DATE NULL,
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    opens_at DATETIME(6) NULL,
    closes_at DATETIME(6) NULL,
    CONSTRAINT ck_term_name CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CONSTRAINT ck_term_dates CHECK (
        (archived=1 AND starts_on IS NULL AND ends_on IS NULL AND opens_at IS NULL AND closes_at IS NULL)
        OR (archived=0 AND starts_on IS NOT NULL AND ends_on IS NOT NULL AND starts_on<=ends_on)
    ),
    CONSTRAINT ck_term_window CHECK (
        (opens_at IS NULL AND closes_at IS NULL)
        OR (opens_at IS NOT NULL AND closes_at IS NOT NULL AND opens_at<closes_at)
    )
) ENGINE=InnoDB;

CREATE TABLE course_offering (
    offering_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    term_id BIGINT UNSIGNED NOT NULL,
    cno BIGINT UNSIGNED NOT NULL,
    section VARCHAR(20) NOT NULL,
    credits DECIMAL(3,1) NOT NULL,
    UNIQUE KEY uq_offering_section(term_id,cno,section),
    CONSTRAINT ck_offering_section CHECK (CHAR_LENGTH(TRIM(section)) > 0),
    CONSTRAINT ck_offering_credits CHECK (credits > 0),
    CONSTRAINT fk_offering_term FOREIGN KEY (term_id) REFERENCES academic_term(term_id),
    CONSTRAINT fk_offering_course FOREIGN KEY (cno) REFERENCES course(cno)
) ENGINE=InnoDB;

CREATE TABLE offering_teacher (
    offering_id BIGINT UNSIGNED NOT NULL,
    teacher_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (offering_id,teacher_id),
    CONSTRAINT fk_offering_teacher_offering FOREIGN KEY (offering_id) REFERENCES course_offering(offering_id),
    CONSTRAINT fk_offering_teacher_teacher FOREIGN KEY (teacher_id) REFERENCES teacher(teacher_id)
) ENGINE=InnoDB;

CREATE TABLE teaching_slot (
    offering_id BIGINT UNSIGNED NOT NULL,
    weekday TINYINT UNSIGNED NOT NULL,
    start_minute SMALLINT UNSIGNED NOT NULL,
    end_minute SMALLINT UNSIGNED NOT NULL,
    location VARCHAR(100) NOT NULL,
    PRIMARY KEY (offering_id,weekday,start_minute),
    KEY ix_slot_location_time (location,weekday,start_minute,end_minute),
    CONSTRAINT fk_slot_offering FOREIGN KEY (offering_id) REFERENCES course_offering(offering_id),
    CONSTRAINT ck_slot_time CHECK (weekday BETWEEN 1 AND 7 AND start_minute<end_minute AND end_minute<=1440),
    CONSTRAINT ck_slot_location CHECK (CHAR_LENGTH(TRIM(location)) > 0)
) ENGINE=InnoDB;

CREATE TABLE section_enrollment (
    sno BIGINT UNSIGNED NOT NULL,
    offering_id BIGINT UNSIGNED NOT NULL,
    grade DECIMAL(5,2) NULL,
    PRIMARY KEY (sno,offering_id),
    CONSTRAINT fk_section_enrollment_student FOREIGN KEY (sno) REFERENCES student(sno),
    CONSTRAINT fk_section_enrollment_offering FOREIGN KEY (offering_id) REFERENCES course_offering(offering_id),
    CONSTRAINT ck_section_grade CHECK (grade IS NULL OR grade BETWEEN 0 AND 100)
) ENGINE=InnoDB;

CREATE TABLE section_request (
    request_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sno BIGINT UNSIGNED NOT NULL,
    offering_id BIGINT UNSIGNED NOT NULL,
    status VARCHAR(9) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    requested_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    decided_at DATETIME(6) NULL,
    pending_slot TINYINT UNSIGNED GENERATED ALWAYS AS (IF(status='PENDING',1,NULL)) STORED,
    UNIQUE KEY uq_section_pending (sno,offering_id,pending_slot),
    KEY ix_section_request_status (offering_id,status),
    CONSTRAINT fk_section_request_student FOREIGN KEY (sno) REFERENCES student(sno),
    CONSTRAINT fk_section_request_offering FOREIGN KEY (offering_id) REFERENCES course_offering(offering_id),
    CONSTRAINT ck_section_request_status CHECK (
        (status='PENDING' AND decided_at IS NULL)
        OR (status IN ('APPROVED','REJECTED','WITHDRAWN') AND decided_at IS NOT NULL)
    )
) ENGINE=InnoDB;

INSERT INTO academic_term(name,archived)
SELECT '历史学期（原系统）',TRUE FROM DUAL
WHERE EXISTS (SELECT 1 FROM sc) OR EXISTS (SELECT 1 FROM teacher_course) OR EXISTS (SELECT 1 FROM enrollment_request);

INSERT INTO course_offering(term_id,cno,section,credits)
SELECT t.term_id,c.cno,'历史班',c.ccredit FROM course c JOIN academic_term t ON t.archived=1
WHERE EXISTS (SELECT 1 FROM sc WHERE cno=c.cno)
   OR EXISTS (SELECT 1 FROM teacher_course WHERE cno=c.cno)
   OR EXISTS (SELECT 1 FROM enrollment_request WHERE cno=c.cno);

INSERT INTO offering_teacher SELECT o.offering_id,tc.teacher_id
FROM teacher_course tc JOIN course_offering o USING(cno);
INSERT INTO section_enrollment SELECT sc.sno,o.offering_id,sc.grade
FROM sc JOIN course_offering o USING(cno);
INSERT INTO section_request(request_id,sno,offering_id,status,requested_at,decided_at)
SELECT e.request_id,e.sno,o.offering_id,e.status,e.requested_at,e.decided_at
FROM enrollment_request e JOIN course_offering o USING(cno);

-- Original rows remain available to the DBA as historical snapshots.
ALTER TABLE sc DROP FOREIGN KEY fk_sc_student, DROP FOREIGN KEY fk_sc_course;
ALTER TABLE teacher_course DROP FOREIGN KEY fk_teaching_teacher, DROP FOREIGN KEY fk_teaching_course;
ALTER TABLE enrollment_request DROP FOREIGN KEY fk_request_student, DROP FOREIGN KEY fk_request_course;

