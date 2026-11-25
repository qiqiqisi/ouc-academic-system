package com.ouc.academic;

import static com.ouc.academic.AcademicData.View.*;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class RoleRecords {
    private final AuthService auth;
    private final AcademicData data;
    private final SemesterRecords semesters;
    RoleRecords(AuthService auth, AcademicData data, SemesterRecords semesters) {
        this.auth = auth;
        this.data = data;
        this.semesters = semesters;
    }

    Map<String, Object> teacher(AuthService.Session session) {
        auth.require(session, "TEACHER", false);
        return data.one("""
                SELECT CAST(teacher_id AS CHAR) teacherId,tname,d.name tdept,hometown,honors,photo IS NOT NULL hasPhoto
                FROM teacher JOIN department d USING(department_id) WHERE account_id=?
                """, session.id());
    }

    AcademicData.Page teaching(AuthService.Session session, String term, AcademicData.ListRequest paging) {
        return semesters.offerings(session, "TEACHER", term, "", paging);
    }

    Map<String, Object> student(AuthService.Session session) {
        auth.require(session, "STUDENT", false);
        return data.one("""
                SELECT CAST(sno AS CHAR) sno,sname,ssex,sage,d.name sdept,hometown,honors,photo IS NOT NULL hasPhoto
                FROM student JOIN academic_class USING(class_id) JOIN department d USING(department_id) WHERE account_id=?
                """, session.id());
    }

    Map<String, Object> studentClass(AuthService.Session session) {
        auth.require(session, "STUDENT", false);
        return data.one("""
                SELECT c.class_name className,c.enrollment_year enrollmentYear,d.name departmentName
                FROM student s JOIN academic_class c USING(class_id) JOIN department d USING(department_id) WHERE s.account_id=?
                """, session.id());
    }

    AcademicData.Page studentList(AuthService.Session session, String term, AcademicData.ListRequest paging) {
        auth.require(session, "STUDENT", false);
        return semesters.withSlots(term.isBlank()
                ? data.page(STUDENT_COURSES, paging, "s.account_id=?", session.id())
                : data.page(STUDENT_COURSES, paging, "s.account_id=? AND o.term_id=?", session.id(), Input.parseId(term, "学期")));
    }

    Map<String, Object> gradeSummary(AuthService.Session session, String term) {
        auth.require(session, "STUDENT", false);
        Long termId = term.isBlank() ? null : Input.parseId(term, "学期");
        return data.one("""
                WITH class_averages AS (
                    SELECT s.sno,ROUND(SUM(e.grade*o.credits)/SUM(o.credits),2) weightedAverage,
                           SUM(o.credits) gradedCredits,COUNT(*) gradedCourses
                    FROM student s JOIN section_enrollment e USING(sno) JOIN course_offering o USING(offering_id)
                    WHERE s.class_id=(SELECT class_id FROM student WHERE account_id=?)
                      AND e.grade IS NOT NULL AND (? IS NULL OR o.term_id=?)
                    GROUP BY s.sno
                ), ranked AS (
                    SELECT class_averages.*,RANK() OVER (ORDER BY weightedAverage DESC) classRank
                    FROM class_averages
                )
                SELECT ranked.weightedAverage,COALESCE(ranked.gradedCredits,0) gradedCredits,
                       COALESCE(ranked.gradedCourses,0) gradedCourses,ranked.classRank,
                       (SELECT COUNT(*) FROM class_averages) classParticipants
                FROM student s LEFT JOIN ranked USING(sno) WHERE s.account_id=?
                """, session.id(), termId, termId, session.id());
    }
}

@Service
class SecurityEvents {
    private final Accounts accounts;
    SecurityEvents(Accounts accounts) { this.accounts = accounts; }

    static <T> T recordFailure(SecurityEvents events, AuthService.Session session, String action, String type, String id,
                               Supplier<T> operation) {
        try {
            return operation.get();
        } catch (ApiError error) {
            events.failure(session.id(), action, type, id, error.code);
            throw error;
        } catch (DataIntegrityViolationException error) {
            events.failure(session.id(), action, type, id, "DATA_INTEGRITY");
            throw error;
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failure(long actor, String action, String type, String id, String code) {
        String safeId = id != null && id.matches("[0-9]{1,19}(/[0-9]{1,19})?") ? id : null;
        accounts.audit(actor, action, type, safeId, false, code);
    }
}
