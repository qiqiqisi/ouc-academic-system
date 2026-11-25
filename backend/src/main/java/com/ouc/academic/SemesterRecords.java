package com.ouc.academic;

import static com.ouc.academic.AcademicData.View.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SemesterRecords {
    static final String TEACHING = """
            EXISTS (SELECT 1 FROM offering_teacher ot JOIN teacher t USING(teacher_id)
                    WHERE ot.offering_id=o.offering_id AND t.account_id=?)
            """;

    record Slot(int weekday, int startMinute, int endMinute, String location) {
        boolean overlaps(Slot other) {
            return weekday == other.weekday && startMinute < other.endMinute && other.startMinute < endMinute;
        }
    }

    private final AcademicData data;
    private final Accounts accounts;
    private final AuthService auth;

    SemesterRecords(AcademicData data, Accounts accounts, AuthService auth) {
        this.data = data;
        this.accounts = accounts;
        this.auth = auth;
    }

    AcademicData.Page terms(AuthService.Session session, AcademicData.ListRequest paging) {
        auth.require(session, session.role(), false);
        return data.page(TERMS, paging, "1=1");
    }

    @Transactional
    public Map<String, Object> saveTerm(AuthService.Session session, Long id, Input input) {
        begin(session, "ADMIN");
        String name = input.text("name", "学期名称", 50);
        LocalDate start = Input.date(input.text("startsOn", "开始日期", 10));
        LocalDate end = Input.date(input.text("endsOn", "结束日期", 10));
        if (start.isAfter(end)) throw ApiError.bad("学期结束日期须晚于或等于开始日期。");
        if (accounts.exists("""
                SELECT COUNT(*) FROM academic_term WHERE archived=0 AND term_id<>? AND starts_on<=? AND ends_on>=?
                """, id == null ? 0 : id, end, start)) {
            throw ApiError.conflict("TERM_OVERLAP", "日期与另一个正式学期重叠，请调整开始或结束日期。");
        }
        if (id == null) {
            id = accounts.insert("INSERT INTO academic_term(name,starts_on,ends_on) VALUES (?,?,?)", name, start, end);
        } else {
            regularTerm(id);
            boolean hasOfferings = accounts.exists("SELECT COUNT(*) FROM course_offering WHERE term_id=?", id);
            if (hasOfferings && !accounts.exists("SELECT COUNT(*) FROM academic_term WHERE term_id=? AND starts_on=? AND ends_on=?",
                    id, start, end)) throw ApiError.conflict("TERM_IN_USE", "学期已有教学班，日期不能变更。");
            data.update("UPDATE academic_term SET name=?,starts_on=?,ends_on=? WHERE term_id=?", name, start, end, id);
        }
        audit(session, "SAVE_TERM", "ACADEMIC_TERM", id);
        return data.one(TERMS.sql + " WHERE term.term_id=?", id);
    }

    void regularTerm(long termId) {
        if (!accounts.exists("SELECT COUNT(*) FROM academic_term WHERE term_id=? AND archived=0", termId)) {
            throw ApiError.bad("请选择有效的正式学期。");
        }
    }

    AcademicData.Page offerings(AuthService.Session session, String role, String term, String teacher,
                                AcademicData.ListRequest paging) {
        auth.require(session, role, false);
        var args = new ArrayList<>();
        String scope = "1=1";
        if ("TEACHER".equals(role)) {
            scope = TEACHING;
            args.add(session.id());
        } else if (!teacher.isBlank()) {
            scope = "EXISTS (SELECT 1 FROM offering_teacher ot WHERE ot.offering_id=o.offering_id AND ot.teacher_id=?)";
            args.add(Input.parseId(teacher, "教师编号"));
        }
        if (!term.isBlank()) {
            scope += " AND o.term_id=?";
            args.add(Input.parseId(term, "学期"));
        }
        return withSlots(data.page(OFFERINGS, paging, scope, args.toArray()));
    }

    Map<String, Object> offering(AuthService.Session session, String role, long id) {
        auth.require(session, role, false);
        if ("TEACHER".equals(role)) requireTeacher(session, id);
        return offering(id);
    }

    private Map<String, Object> offering(long id) {
        var row = data.one(OFFERINGS.sql + " WHERE o.offering_id=?", id);
        row.put("slots", slots(id));
        row.put("teachers", data.query("""
                SELECT t.teacher_id,t.tname FROM offering_teacher ot JOIN teacher t USING(teacher_id)
                WHERE ot.offering_id=? ORDER BY t.teacher_id
                """, (rs, index) -> Map.of("id", rs.getString(1), "label", rs.getString(2)), id));
        return row;
    }

    AcademicData.Page withSlots(AcademicData.Page page) {
        if (page.items().isEmpty()) return page;
        var ids = page.items().stream().map(row -> Long.parseLong((String) row.get("offeringId"))).distinct().toList();
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        record Meeting(String id, Slot slot) {}
        var schedule = data.query("""
                SELECT offering_id,weekday,start_minute,end_minute,location FROM teaching_slot
                WHERE offering_id IN (%s) ORDER BY weekday,start_minute
                """.formatted(placeholders), (rs, index) -> new Meeting(rs.getString(1),
                new Slot(rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getString(5))), ids.toArray());
        var byOffering = schedule.stream().collect(java.util.stream.Collectors.groupingBy(Meeting::id,
                java.util.stream.Collectors.mapping(Meeting::slot, java.util.stream.Collectors.toList())));
        page.items().forEach(row -> row.put("slots", byOffering.getOrDefault(row.get("offeringId"), List.of())));
        return page;
    }

    private List<Slot> slots(long id) {
        return data.query("""
                SELECT weekday,start_minute,end_minute,location FROM teaching_slot
                WHERE offering_id=? ORDER BY weekday,start_minute
                """, (rs, index) -> new Slot(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getString(4)), id);
    }

    @Transactional
    public Map<String, Object> saveOffering(AuthService.Session session, Long id, Input input) {
        begin(session, "ADMIN");
        long term = input.id("termId");
        long cno = input.numberId("cno", "课程号");
        String section = input.text("section", "教学班号", 20);
        regularTerm(term);
        var teacherNodes = input.data().path("teacherIds");
        if (!teacherNodes.isArray() || teacherNodes.isEmpty() || teacherNodes.size() > 10) {
            throw ApiError.bad("每个教学班须指定 1 至 10 位任课教师。");
        }
        Set<Long> teachers = new LinkedHashSet<>();
        teacherNodes.forEach(node -> teachers.add(Input.idValue(node, "教师编号")));
        var slots = requestedSlots(input);
        long existing = id == null ? 0 : id;
        if (id != null) {
            editable(id);
            if (!accounts.exists("SELECT COUNT(*) FROM course_offering WHERE offering_id=? AND term_id=? AND cno=?", id, term, cno)) {
                throw ApiError.bad("已有教学班的学期与课程编号固定，请新建教学班。");
            }
        }
        checkSchedule(term, existing, teachers, slots);
        if (id == null) {
            var course = data.one("SELECT ccredit FROM course WHERE cno=?", cno);
            id = accounts.insert("INSERT INTO course_offering(term_id,cno,section,credits) VALUES (?,?,?,?)",
                    term, cno, section, course.get("ccredit"));
        } else {
            data.update("UPDATE course_offering SET section=? WHERE offering_id=?", section, id);
            clearSchedule(id);
        }
        for (long teacher : teachers) data.update("INSERT INTO offering_teacher VALUES (?,?)", id, teacher);
        for (Slot slot : slots) data.update("INSERT INTO teaching_slot VALUES (?,?,?,?,?)",
                id, slot.weekday(), slot.startMinute(), slot.endMinute(), slot.location());
        audit(session, "SAVE_OFFERING", "COURSE_OFFERING", id);
        return offering(id);
    }

    @Transactional
    public void removeOffering(AuthService.Session session, long id) {
        begin(session, "ADMIN");
        editable(id);
        clearSchedule(id);
        data.update("DELETE FROM course_offering WHERE offering_id=?", id);
        audit(session, "DELETE_OFFERING", "COURSE_OFFERING", id);
    }

    private void clearSchedule(long id) {
        data.update("DELETE FROM teaching_slot WHERE offering_id=?", id);
        data.update("DELETE FROM offering_teacher WHERE offering_id=?", id);
    }

    private void editable(long id) {
        var offering = offering(id);
        if (Boolean.TRUE.equals(offering.get("archived")) || accounts.exists("""
                SELECT (EXISTS (SELECT 1 FROM section_request WHERE offering_id=?)
                        OR EXISTS (SELECT 1 FROM section_enrollment WHERE offering_id=?))
                """, id, id)) {
            throw ApiError.conflict("OFFERING_IN_USE", "历史教学班或已有选课记录的教学班保持原授课信息。");
        }
    }

    private List<Slot> requestedSlots(Input input) {
        var nodes = input.data().path("slots");
        if (!nodes.isArray() || nodes.isEmpty() || nodes.size() > 12) throw ApiError.bad("请输入 1 至 12 个每周上课时段。");
        List<Slot> slots = new ArrayList<>();
        for (var node : nodes) {
            var row = new Input(node);
            var slot = new Slot(row.integer("weekday", "星期", 1, 7),
                    row.integer("startMinute", "上课时间", 0, 1439),
                    row.integer("endMinute", "下课时间", 1, 1440), row.text("location", "上课地点", 100));
            if (slot.startMinute() >= slot.endMinute() || slots.stream().anyMatch(slot::overlaps)) {
                throw ApiError.bad("同一教学班的上课时段不能重叠，且下课时间须晚于上课时间。");
            }
            slots.add(slot);
        }
        return slots;
    }

    private void checkSchedule(long term, long id, Set<Long> teachers, List<Slot> slots) {
        String teacherMarks = String.join(",", java.util.Collections.nCopies(teachers.size(), "?"));
        for (Slot slot : slots) {
            var args = new ArrayList<>(List.of(term, id, slot.weekday(), slot.endMinute(), slot.startMinute(), slot.location()));
            args.addAll(teachers);
            if (accounts.exists("""
                    SELECT COUNT(*) FROM teaching_slot ts JOIN course_offering o USING(offering_id)
                    WHERE o.term_id=? AND o.offering_id<>? AND ts.weekday=? AND ts.start_minute<? AND ?<ts.end_minute
                    AND (ts.location=? OR EXISTS (SELECT 1 FROM offering_teacher ot WHERE ot.offering_id=o.offering_id
                        AND ot.teacher_id IN (%s)))
                    """.formatted(teacherMarks), args.toArray())) {
                throw ApiError.conflict("SCHEDULE_CONFLICT", "该时段的教师或上课地点已用于另一教学班。");
            }
        }
    }

    void requireTeacher(AuthService.Session session, long id) {
        if (!accounts.exists("SELECT COUNT(*) FROM course_offering o WHERE o.offering_id=? AND " + TEACHING, id, session.id())) {
            throw ApiError.denied();
        }
    }

    void begin(AuthService.Session session, String role) {
        accounts.lockAnchor();
        auth.require(session, role, true);
    }

    void audit(AuthService.Session session, String action, String target, long id) {
        accounts.audit(session.id(), action, target, Long.toString(id), true, null);
    }
}
