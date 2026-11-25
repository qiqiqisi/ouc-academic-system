package com.ouc.academic;

import static com.ouc.academic.AcademicData.View.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class EnrollmentWorkflow {
    record Window(String opensAt, String closesAt, boolean open, boolean scheduled) {}

    private static final String OCCUPIED = """
            SELECT offering_id,'ENROLLED' source FROM section_enrollment WHERE sno=?
            UNION ALL SELECT offering_id,'PENDING' FROM section_request WHERE sno=? AND pending_slot=1
            """;

    private final AuthService auth;
    private final Accounts accounts;
    private final AcademicData data;
    private final SemesterRecords semesters;

    EnrollmentWorkflow(AuthService auth, Accounts accounts, AcademicData data, SemesterRecords semesters) {
        this.auth = auth;
        this.accounts = accounts;
        this.data = data;
        this.semesters = semesters;
    }

    Window window(AuthService.Session session, String role, long term) {
        auth.require(session, role, false);
        return window(term);
    }

    private Window window(long term) {
        var rows = data.query("""
                SELECT opens_at,closes_at,opens_at<=UTC_TIMESTAMP(6) AND UTC_TIMESTAMP(6)<closes_at is_open,
                       opens_at>UTC_TIMESTAMP(6) scheduled
                FROM academic_term WHERE term_id=?
                """, (rs, index) -> {
            var opens = rs.getObject("opens_at", LocalDateTime.class);
            var closes = rs.getObject("closes_at", LocalDateTime.class);
            return new Window(iso(opens), iso(closes), rs.getBoolean("is_open"), rs.getBoolean("scheduled"));
        }, term);
        if (rows.isEmpty()) throw ApiError.missing();
        return rows.get(0);
    }

    private static String iso(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC).toString();
    }

    @Transactional
    public Window setWindow(AuthService.Session session, long term, Input input) {
        semesters.begin(session, "ADMIN");
        semesters.regularTerm(term);
        var opens = instant(input, "opensAt");
        var closes = instant(input, "closesAt");
        if ((opens == null) != (closes == null) || opens != null && !opens.isBefore(closes)) {
            throw ApiError.bad("请设置完整的选课时段，结束时间须晚于开始时间。");
        }
        data.update("UPDATE academic_term SET opens_at=?,closes_at=? WHERE term_id=?", opens, closes, term);
        semesters.audit(session, "SET_ENROLLMENT_WINDOW", "ACADEMIC_TERM", term);
        return window(term);
    }

    static LocalDateTime instant(Input input, String field) {
        if (input.data().path(field).isNull()) return null;
        try {
            var time = LocalDateTime.ofInstant(Instant.parse(input.text(field, "时间", 35)), ZoneOffset.UTC);
            if (time.getYear() >= 1900 && time.getYear() <= 9998 && time.getNano() == 0) return time;
        } catch (DateTimeParseException ignored) {
            // Invalid timestamps use the same form error.
        }
        throw ApiError.bad("请输入有效的时间，精确到秒。");
    }

    AcademicData.Page catalog(AuthService.Session session, long term, AcademicData.ListRequest paging) {
        auth.require(session, "STUDENT", false);
        long sno = student(session);
        var page = semesters.withSlots(data.page(CATALOG, paging, "s.sno=? AND o.term_id=? AND term.archived=0", sno, term));
        if (page.items().isEmpty()) return page;
        List<Long> ids = page.items().stream().map(row -> Long.parseLong((String) row.get("offeringId"))).toList();
        var outcomes = eligibility(sno, ids);
        page.items().forEach(row -> row.put("eligibility", outcomes.get(row.get("offeringId"))));
        return page;
    }

    AcademicData.Page requests(AuthService.Session session, String role, Long offering, String term, String status,
                               AcademicData.ListRequest paging) {
        auth.require(session, role, false);
        if (!List.of("", "PENDING", "APPROVED", "REJECTED", "WITHDRAWN").contains(status)) {
            throw ApiError.bad("请选择有效的申请状态。");
        }
        String condition = switch (role) {
            case "ADMIN" -> "1=1";
            case "TEACHER" -> SemesterRecords.TEACHING + " AND o.offering_id=?";
            case "STUDENT" -> "s.account_id=?";
            default -> throw ApiError.denied();
        };
        var values = new ArrayList<>();
        if (!"ADMIN".equals(role)) values.add(session.id());
        if ("TEACHER".equals(role)) {
            semesters.requireTeacher(session, offering);
            values.add(offering);
        }
        if (!term.isBlank()) {
            condition += " AND o.term_id=?";
            values.add(Input.parseId(term, "学期"));
        }
        if (!status.isEmpty()) {
            condition += " AND e.status=?";
            values.add(status);
        }
        return data.page(REQUESTS, paging, condition, values.toArray());
    }

    AcademicData.Page teacherEnrollments(AuthService.Session session, long id, AcademicData.ListRequest paging) {
        auth.require(session, "TEACHER", false);
        semesters.requireTeacher(session, id);
        return data.page(ENROLLMENTS, paging, SemesterRecords.TEACHING + " AND o.offering_id=?", session.id(), id);
    }

    @Transactional
    public Map<String, Object> submit(AuthService.Session session, Input input) {
        semesters.begin(session, "STUDENT");
        long id = input.id("offeringId");
        var offering = data.one("SELECT term_id termId FROM course_offering WHERE offering_id=?", id);
        if (!window(((Number) offering.get("termId")).longValue()).open()) {
            throw ApiError.conflict("ENROLLMENT_CLOSED", "该学期未开放选课申请。");
        }
        long sno = student(session);
        checkEligibility(sno, id);
        long requestId = accounts.insert("INSERT INTO section_request(sno,offering_id) VALUES (?,?)", sno, id);
        semesters.audit(session, "REQUEST_ENROLLMENT", "SECTION_REQUEST", requestId);
        return request(requestId);
    }

    @Transactional
    public Map<String, Object> withdraw(AuthService.Session session, long id) {
        semesters.begin(session, "STUDENT");
        var row = scopedRequest(id, "s.account_id=?", session.id());
        requirePending(row);
        transition(id, "WITHDRAWN");
        semesters.audit(session, "WITHDRAW_ENROLLMENT", "SECTION_REQUEST", id);
        return request(id);
    }

    @Transactional
    public Map<String, Object> decide(AuthService.Session session, String role, long id, Input input) {
        semesters.begin(session, role);
        String next = decision(input);
        var row = "TEACHER".equals(role) ? scopedRequest(id, SemesterRecords.TEACHING, session.id()) : request(id);
        requirePending(row);
        if ("APPROVED".equals(next)) {
            long sno = Long.parseLong((String) row.get("sno"));
            long offering = Long.parseLong((String) row.get("offeringId"));
            // Release this request's reservation inside the same transaction before recalculating eligibility.
            transition(id, next);
            checkEligibility(sno, offering);
            data.update("INSERT INTO section_enrollment(sno,offering_id) VALUES (?,?)", sno, offering);
        } else {
            transition(id, next);
        }
        semesters.audit(session, "APPROVED".equals(next) ? "APPROVE_ENROLLMENT" : "REJECT_ENROLLMENT", "SECTION_REQUEST", id);
        return request(id);
    }

    private void transition(long id, String status) {
        data.update("UPDATE section_request SET status=?,decided_at=UTC_TIMESTAMP(6) WHERE request_id=?", status, id);
    }

    static String decision(Input input) {
        String next = input.text("status", "审核结果", 8);
        if (!List.of("APPROVED", "REJECTED").contains(next)) throw ApiError.bad("请选择同意或拒绝。");
        return next;
    }

    static void requirePending(Map<String, Object> row) {
        if (!"PENDING".equals(row.get("status"))) {
            throw ApiError.conflict("REQUEST_DECIDED", "这条申请已经处理，请刷新列表。");
        }
    }

    @Transactional
    public Map<String, Object> grade(AuthService.Session session, String role, long sno, long id, Input input) {
        semesters.begin(session, role);
        if ("TEACHER".equals(role)) semesters.requireTeacher(session, id);
        BigDecimal grade = input.decimal("grade", "成绩", 2, "0", "100", true);
        BigDecimal expected = input.decimal("expectedGrade", "原成绩", 2, "0", "100", true);
        enrollment(sno, id);
        if (data.update("UPDATE section_enrollment SET grade=? WHERE sno=? AND offering_id=? AND grade <=> ?",
                grade, sno, id, expected) == 0) throw ApiError.conflict("STALE_VALUE", "成绩已被修改，请刷新后重试。");
        accounts.audit(session.id(), grade == null ? "CLEAR_GRADE" : "SET_GRADE", "ENROLLMENTS", sno + "/" + id, true, null);
        return enrollment(sno, id);
    }

    Map<String, Object> enrollment(long sno, long id) {
        return data.one(ENROLLMENTS.sql + " WHERE sc.sno=? AND o.offering_id=?", sno, id);
    }

    long student(AuthService.Session session) {
        return data.query("SELECT sno FROM student WHERE account_id=?", (rs, index) -> rs.getLong(1), session.id()).get(0);
    }

    private Map<String, String> eligibility(long sno, List<Long> ids) {
        String marks = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        var parameters = new ArrayList<>(List.of(sno, sno, sno));
        parameters.addAll(ids);
        return data.query("""
                WITH occupied AS (%s)
                SELECT candidate.offering_id,CASE
                    WHEN EXISTS (SELECT 1 FROM occupied r JOIN course_offering o USING(offering_id)
                        WHERE o.term_id=candidate.term_id AND o.cno=candidate.cno AND r.source='ENROLLED') THEN 'ENROLLED'
                    WHEN EXISTS (SELECT 1 FROM occupied r JOIN course_offering o USING(offering_id)
                        WHERE o.term_id=candidate.term_id AND o.cno=candidate.cno AND r.source='PENDING') THEN 'PENDING'
                    WHEN c.cpno IS NOT NULL AND NOT EXISTS (
                        SELECT 1 FROM section_enrollment e JOIN course_offering p USING(offering_id)
                        JOIN academic_term pt ON pt.term_id=p.term_id
                        WHERE e.sno=? AND p.cno=c.cpno
                        AND (pt.archived=1 OR pt.starts_on<=ct.starts_on)) THEN 'PREREQUISITE_REQUIRED'
                    WHEN EXISTS (SELECT 1 FROM occupied r JOIN course_offering o USING(offering_id)
                        JOIN teaching_slot prior_slot ON prior_slot.offering_id=o.offering_id
                        JOIN teaching_slot next_slot ON next_slot.offering_id=candidate.offering_id
                         AND prior_slot.weekday=next_slot.weekday
                         AND prior_slot.start_minute<next_slot.end_minute AND next_slot.start_minute<prior_slot.end_minute
                        WHERE o.term_id=candidate.term_id) THEN 'TIMETABLE_CONFLICT'
                    ELSE 'AVAILABLE' END eligibility
                FROM course_offering candidate JOIN course c USING(cno) JOIN academic_term ct USING(term_id)
                WHERE candidate.offering_id IN (%s)
                """.formatted(OCCUPIED, marks), (rs, index) -> Map.entry(rs.getString(1), rs.getString(2)),
                parameters.toArray()).stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private void checkEligibility(long sno, long id) {
        String state = eligibility(sno, List.of(id)).get(Long.toString(id));
        if (state == null) throw ApiError.missing();
        switch (state) {
            case "ENROLLED" -> throw ApiError.conflict("ALREADY_ENROLLED", "你已选过该学期的这门课程。");
            case "PENDING" -> throw ApiError.conflict("REQUEST_PENDING", "该学期同一门课已有待处理申请。");
            case "PREREQUISITE_REQUIRED" -> throw ApiError.conflict("PREREQUISITE_REQUIRED", "请先取得先修课程的正式选课记录。");
            case "TIMETABLE_CONFLICT" -> throw ApiError.conflict("TIMETABLE_CONFLICT", "上课时间与已选课程或待审核申请重叠。");
            default -> { }
        }
    }

    private Map<String, Object> scopedRequest(long id, String conditions, long account) {
        try {
            return data.one(REQUESTS.sql + " WHERE e.request_id=? AND " + conditions, id, account);
        } catch (ApiError error) {
            if (error.status == 404) throw ApiError.denied();
            throw error;
        }
    }

    private Map<String, Object> request(long id) {
        return data.one(REQUESTS.sql + " WHERE e.request_id=?", id);
    }
}
