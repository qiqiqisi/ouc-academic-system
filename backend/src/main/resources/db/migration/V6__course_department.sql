CREATE TABLE course_department (
    cno BIGINT UNSIGNED NOT NULL,
    department_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (cno,department_id),
    CONSTRAINT fk_course_department_course FOREIGN KEY (cno) REFERENCES course(cno),
    CONSTRAINT fk_course_department_department FOREIGN KEY (department_id) REFERENCES department(department_id)
) ENGINE=InnoDB;

INSERT INTO course_department(cno,department_id)
SELECT DISTINCT o.cno,t.department_id
FROM course_offering o JOIN offering_teacher ot USING(offering_id) JOIN teacher t USING(teacher_id);

INSERT INTO department(name)
SELECT '待归属学院' FROM DUAL
WHERE EXISTS (SELECT 1 FROM course c WHERE NOT EXISTS (SELECT 1 FROM course_department cd WHERE cd.cno=c.cno))
  AND NOT EXISTS (SELECT 1 FROM department WHERE name='待归属学院');

INSERT INTO course_department(cno,department_id)
SELECT c.cno,d.department_id FROM course c JOIN department d ON d.name='待归属学院'
WHERE NOT EXISTS (SELECT 1 FROM course_department cd WHERE cd.cno=c.cno);
