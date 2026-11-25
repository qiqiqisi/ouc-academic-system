package com.ouc.academic;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
class AcademicData {
    record Page(List<Map<String, Object>> items, int page, int size, long total) {}
    record ListRequest(int page, int size, String search, String sort, String direction) {
        ListRequest {
            if (page < 0 || page > 1_000_000 || size < 1 || size > 100 || search.length() > 100
                    || !List.of("asc", "desc").contains(direction)) throw ApiError.bad("请检查分页、搜索和排序参数。");
            search = search.strip();
        }
    }

    enum View {
        STUDENTS("""
                SELECT CAST(s.sno AS CHAR) sno,s.sname,s.ssex,s.sage,d.name sdept,CAST(s.class_id AS CHAR) classId,
                       c.class_name className,CAST(s.account_id AS CHAR) accountId,a.username
                FROM student s JOIN academic_class c USING(class_id) JOIN department d USING(department_id)
                JOIN sys_account a USING(account_id)
                """, "s.sno", "concat_ws(' ',s.sno,s.sname,d.name,c.class_name,a.username)",
                Map.of("sno", "s.sno", "sname", "s.sname", "sdept", "d.name", "className", "c.class_name")),
        TEACHERS("""
                SELECT CAST(t.teacher_id AS CHAR) teacherId,t.tname,d.name tdept,CAST(d.department_id AS CHAR) departmentId,
                       CAST(t.account_id AS CHAR) accountId,a.username,
                       (SELECT COUNT(*) FROM offering_teacher ot WHERE ot.teacher_id=t.teacher_id) courseCount
                FROM teacher t JOIN department d USING(department_id) JOIN sys_account a USING(account_id)
                """, "t.teacher_id", "concat_ws(' ',t.tname,d.name,a.username)",
                Map.of("teacherId", "t.teacher_id", "tname", "t.tname", "tdept", "d.name", "courseCount", "courseCount")),
        CLASSES("""
                SELECT CAST(c.class_id AS CHAR) classId,c.class_name className,c.enrollment_year enrollmentYear,
                       CAST(d.department_id AS CHAR) departmentId,d.name departmentName,
                       (SELECT COUNT(*) FROM student s WHERE s.class_id=c.class_id) studentCount
                FROM academic_class c JOIN department d USING(department_id)
                """, "c.class_id", "concat_ws(' ',c.class_name,c.enrollment_year,d.name)",
                Map.of("classId", "c.class_id", "className", "c.class_name", "enrollmentYear", "c.enrollment_year",
                        "studentCount", "studentCount")),
        COURSES("""
                SELECT CAST(c.cno AS CHAR) cno,c.cname,CAST(c.cpno AS CHAR) cpno,p.cname prerequisiteName,c.ccredit,
                       (SELECT GROUP_CONCAT(d.name ORDER BY d.department_id SEPARATOR '、')
                        FROM course_department cd JOIN department d USING(department_id) WHERE cd.cno=c.cno) departmentNames
                FROM course c LEFT JOIN course p ON c.cpno=p.cno
                """, "c.cno", "concat_ws(' ',c.cno,c.cname,p.cname)",
                Map.of("cno", "c.cno", "cname", "c.cname", "ccredit", "c.ccredit")),
        ENROLLMENTS("""
                SELECT CAST(sc.sno AS CHAR) sno,s.sname,CAST(c.cno AS CHAR) cno,c.cname,sc.grade,
                       CAST(o.offering_id AS CHAR) offeringId,o.section,term.name termName
                FROM section_enrollment sc JOIN student s USING(sno) JOIN course_offering o USING(offering_id)
                JOIN course c USING(cno) JOIN academic_term term USING(term_id)
                """, "sc.sno, o.offering_id", "concat_ws(' ',sc.sno,s.sname,c.cno,c.cname,term.name,o.section)",
                Map.of("sno", "sc.sno", "sname", "s.sname", "cno", "c.cno", "cname", "c.cname", "grade", "sc.grade")),
        ACCOUNTS("""
                SELECT CAST(a.account_id AS CHAR) accountId,a.username,a.status,a.profile_kind profileKind,
                       a.must_change_password mustChangePassword,a.totp_enabled totpEnabled,a.last_login_at lastLoginAt,
                       COALESCE(CAST(s.sno AS CHAR),CAST(t.teacher_id AS CHAR)) profileId,
                       COALESCE(s.sname,t.tname) profileName,
                       (SELECT GROUP_CONCAT(r.role_code ORDER BY r.role_id) FROM sys_account_role ar
                        JOIN sys_role r USING(role_id) WHERE ar.account_id=a.account_id) roleCodes
                FROM sys_account a LEFT JOIN student s ON s.account_id=a.account_id
                LEFT JOIN teacher t ON t.account_id=a.account_id
                """, "a.account_id", "concat_ws(' ',a.username,s.sname,t.tname)",
                Map.of("accountId", "a.account_id", "username", "a.username", "status", "a.status")),
        AUDIT("""
                SELECT CAST(l.audit_id AS CHAR) auditId,CAST(l.actor_account_id AS CHAR) actorAccountId,a.username,
                       l.action,l.target_type targetType,l.target_id targetId,l.outcome,l.created_at createdAt,
                       JSON_UNQUOTE(JSON_EXTRACT(l.detail_json,'$.code')) resultCode
                FROM sys_audit_log l LEFT JOIN sys_account a ON l.actor_account_id=a.account_id
                """, "l.audit_id", "concat_ws(' ',l.action,a.username,l.target_id)",
                Map.of("auditId", "l.audit_id", "createdAt", "l.created_at", "action", "l.action")),
        DEPARTMENTS("""
                SELECT CAST(d.department_id AS CHAR) departmentId,d.name
                FROM department d
                """, "d.department_id", "d.name", Map.of("name", "d.name")),
        TERMS("""
                SELECT CAST(term.term_id AS CHAR) termId,term.name,term.starts_on startsOn,term.ends_on endsOn,term.archived
                FROM academic_term term
                """, "term.term_id", "term.name", Map.of("name", "term.name")),
        OFFERINGS("""
                SELECT CAST(o.offering_id AS CHAR) offeringId,CAST(o.term_id AS CHAR) termId,
                       CAST(c.cno AS CHAR) cno,c.cname,o.credits ccredit,o.section,term.name termName,term.archived,
                       p.cname prerequisiteName,
                       (SELECT GROUP_CONCAT(d.name ORDER BY d.department_id SEPARATOR '、')
                        FROM course_department cd JOIN department d USING(department_id) WHERE cd.cno=c.cno) departmentNames,
                       (SELECT GROUP_CONCAT(t.tname ORDER BY t.teacher_id SEPARATOR '、')
                        FROM offering_teacher ot JOIN teacher t USING(teacher_id) WHERE ot.offering_id=o.offering_id) teacherNames,
                       (SELECT COUNT(*) FROM section_enrollment e WHERE e.offering_id=o.offering_id) studentCount,
                       (SELECT COUNT(*) FROM section_request r WHERE r.offering_id=o.offering_id AND r.status='PENDING') pendingCount
                FROM course_offering o JOIN course c USING(cno) JOIN academic_term term USING(term_id)
                LEFT JOIN course p ON c.cpno=p.cno
                """, "o.offering_id", "concat_ws(' ',c.cno,c.cname,o.section,term.name)",
                Map.of("cno", "c.cno", "cname", "c.cname")),
        REQUESTS("""
                SELECT CAST(e.request_id AS CHAR) requestId,CAST(e.sno AS CHAR) sno,s.sname,
                       CAST(c.cno AS CHAR) cno,c.cname,e.status,e.requested_at requestedAt,e.decided_at decidedAt,
                       CAST(o.offering_id AS CHAR) offeringId,o.section,term.name termName
                FROM section_request e JOIN student s USING(sno) JOIN course_offering o USING(offering_id)
                JOIN course c USING(cno) JOIN academic_term term USING(term_id)
                """, "e.request_id", "concat_ws(' ',s.sno,s.sname,c.cno,c.cname)",
                Map.of("requestedAt", "e.requested_at", "cno", "c.cno", "sno", "s.sno", "status", "e.status")),
        CATALOG("""
                SELECT CAST(o.offering_id AS CHAR) offeringId,CAST(c.cno AS CHAR) cno,c.cname,
                       o.credits ccredit,p.cname prerequisiteName,o.section,term.name termName,
                       (SELECT GROUP_CONCAT(d.name ORDER BY d.department_id SEPARATOR '、')
                        FROM course_department cd JOIN department d USING(department_id) WHERE cd.cno=c.cno) departmentNames,
                       (SELECT GROUP_CONCAT(t.tname ORDER BY t.teacher_id SEPARATOR '、')
                        FROM offering_teacher ot JOIN teacher t USING(teacher_id) WHERE ot.offering_id=o.offering_id) teacherNames
                FROM student s CROSS JOIN course_offering o JOIN course c USING(cno) JOIN academic_term term USING(term_id)
                LEFT JOIN course p ON c.cpno=p.cno
                """, "o.offering_id", "concat_ws(' ',c.cno,c.cname,p.cname,o.section)", Map.of("cno", "c.cno", "cname", "c.cname")),
        PROFILE_REQUESTS("""
                SELECT CAST(r.request_id AS CHAR) requestId,CAST(r.account_id AS CHAR) accountId,
                       CAST(r.sno AS CHAR) sno,CAST(r.teacher_id AS CHAR) teacherId,
                       r.previous_name previousName,r.proposed_name proposedName,
                       r.previous_sex previousSex,r.previous_age previousAge,r.proposed_sex proposedSex,r.proposed_age proposedAge,
                       r.hometown,r.honors,
                       r.photo_action photoAction,r.photo IS NOT NULL hasPhoto,r.status,r.review_note reviewNote,
                       r.submitted_at submittedAt,r.reviewed_at reviewedAt
                FROM profile_request r
                """, "r.request_id", "concat_ws(' ',r.previous_name,r.proposed_name,r.sno,r.teacher_id)",
                Map.of("status", "r.status", "submittedAt", "r.submitted_at")),
        NOTICES("""
                SELECT CAST(n.notice_id AS CHAR) noticeId,n.category,n.title,n.body,n.published_at publishedAt,n.visible
                FROM campus_notice n
                """, "n.notice_id", "concat_ws(' ',n.title,n.body)", Map.of("publishedAt", "n.published_at")),
        AWARD_ROUNDS("""
                SELECT CAST(r.round_id AS CHAR) roundId,CAST(r.term_id AS CHAR) termId,term.name termName,
                       r.title,r.category,r.description,r.opens_at opensAt,r.closes_at closesAt,r.closed,
                       (r.closed=0 AND r.opens_at<=UTC_TIMESTAMP(6) AND UTC_TIMESTAMP(6)<r.closes_at) isOpen
                FROM award_round r JOIN academic_term term USING(term_id)
                """, "r.round_id", "concat_ws(' ',r.title,term.name)", Map.of("opensAt", "r.opens_at")),
        AWARD_APPLICATIONS("""
                SELECT CAST(a.application_id AS CHAR) applicationId,CAST(a.round_id AS CHAR) roundId,CAST(s.sno AS CHAR) sno,
                       s.sname,r.title,a.hometown_snapshot hometown,a.honors_snapshot honors,a.statement,a.status,
                       a.review_note reviewNote,a.submitted_at submittedAt,a.reviewed_at reviewedAt
                FROM award_application a JOIN student s USING(sno) JOIN award_round r USING(round_id)
                """, "a.application_id", "concat_ws(' ',r.title,s.sno,s.sname)", Map.of("status", "a.status")),
        STUDENT_COURSES("""
                SELECT CAST(o.offering_id AS CHAR) offeringId,CAST(c.cno AS CHAR) cno,c.cname,o.credits ccredit,
                       p.cname prerequisiteName,sc.grade,o.section,term.name termName,
                       (SELECT GROUP_CONCAT(d.name ORDER BY d.department_id SEPARATOR '、')
                        FROM course_department cd JOIN department d USING(department_id) WHERE cd.cno=c.cno) departmentNames
                FROM student s JOIN section_enrollment sc USING(sno) JOIN course_offering o USING(offering_id)
                JOIN course c USING(cno) JOIN academic_term term USING(term_id) LEFT JOIN course p ON c.cpno=p.cno
                """, "o.offering_id", "concat_ws(' ',c.cno,c.cname,o.section,term.name)",
                Map.of("cno", "c.cno", "cname", "c.cname", "grade", "sc.grade"));

        final String sql;
        final String key;
        final String searchable;
        final Map<String, String> sorts;
        View(String sql, String key, String searchable, Map<String, String> sorts) {
            this.sql = sql;
            this.key = key;
            this.searchable = searchable;
            this.sorts = sorts;
        }
    }

    private final JdbcTemplate db;
    AcademicData(JdbcTemplate db) { this.db = db; }

    int update(String sql, Object... arguments) { return db.update(sql, arguments); }
    <T> List<T> query(String sql, RowMapper<T> mapper, Object... arguments) { return db.query(sql, mapper, arguments); }

    Page page(View view, ListRequest request, String condition, Object... values) {
        String direction = "desc".equals(request.direction()) ? " DESC" : " ASC";
        String keys = view.key.replace(", ", direction + ", ") + direction;
        String sort = view.sorts.get(request.sort());
        if (!request.sort().isEmpty() && sort == null) throw ApiError.bad("该字段不能排序。");
        String order = sort == null || view.key.equals(sort) ? keys : sort + direction + ", " + keys;
        List<Object> parameters = new ArrayList<>(java.util.Arrays.asList(values));
        String where = " WHERE (" + condition + ")";
        if (!request.search().isEmpty()) {
            where += " AND LOCATE(?," + view.searchable + ") > 0";
            parameters.add(request.search());
        }
        String from = view.sql.substring(view.sql.indexOf("\nFROM "));
        long total = db.queryForObject("SELECT COUNT(*) " + from + where, Long.class, parameters.toArray());
        parameters.add(request.size());
        parameters.add((long) request.page() * request.size());
        var result = db.queryForList(view.sql + where + " ORDER BY " + order + " LIMIT ? OFFSET ?", parameters.toArray());
        result.forEach(AcademicData::normalize);
        return new Page(result, request.page(), request.size(), total);
    }

    Map<String, Object> one(String sql, Object... values) {
        var result = db.queryForList(sql, values);
        if (result.isEmpty()) throw ApiError.missing();
        var row = result.get(0);
        normalize(row);
        return row;
    }

    private static void normalize(Map<String, Object> row) {
        row.replaceAll((key, value) -> {
            if (value instanceof Timestamp time) return time.toInstant().toString();
            if (value instanceof java.sql.Date date) return date.toLocalDate().toString();
            if (value instanceof LocalDateTime time) return time.toInstant(ZoneOffset.UTC).toString();
            return value;
        });
        if (row.containsKey("roleCodes")) {
            Object value = row.remove("roleCodes");
            row.put("roles", value == null ? List.of() : List.of(value.toString().split(",")));
        }
    }
}
