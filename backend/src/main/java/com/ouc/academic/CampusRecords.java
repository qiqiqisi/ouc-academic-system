package com.ouc.academic;

import static com.ouc.academic.AcademicData.View.*;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CampusRecords {
    private static final List<String> NOTICE_TYPES = List.of("NOTICE","ENROLLMENT","SPORTS","PUBLIC","AWARD");
    private static final List<String> AWARD_TYPES = List.of("SCHOLARSHIP","AID","HONOR");
    private final AcademicData data;
    private final Accounts accounts;
    private final AuthService auth;
    private final SemesterRecords semesters;

    CampusRecords(AcademicData data, Accounts accounts, AuthService auth, SemesterRecords semesters) {
        this.data = data;
        this.accounts = accounts;
        this.auth = auth;
        this.semesters = semesters;
    }

    AcademicData.Page notices(AuthService.Session session, boolean manage, String category, AcademicData.ListRequest paging) {
        auth.require(session, manage ? "ADMIN" : session.role(), false);
        String scope = manage ? "1=1" : "n.visible=1";
        if (category.isBlank()) return data.page(NOTICES, paging, scope);
        if (!NOTICE_TYPES.contains(category)) throw ApiError.bad("请选择有效的通知类别。");
        return data.page(NOTICES, paging, scope + " AND n.category=?", category);
    }

    Map<String, Object> notice(AuthService.Session session, long id) {
        auth.require(session, session.role(), false);
        return data.one(NOTICES.sql + " WHERE n.notice_id=? AND (n.visible=1 OR ?='ADMIN')", id, session.role());
    }

    @Transactional
    public Map<String, Object> saveNotice(AuthService.Session session, Long id, Input input) {
        semesters.begin(session, "ADMIN");
        String title = input.text("title", "标题", 120);
        String body = input.text("body", "正文", 6000);
        String category = input.text("category", "通知类别", 12);
        if (!NOTICE_TYPES.contains(category)) throw ApiError.bad("请选择有效的通知类别。");
        boolean visible = input.bool("visible", "发布状态");
        if (id == null) {
            id = accounts.insert("INSERT INTO campus_notice(category,title,body,visible) VALUES (?,?,?,?)",
                    category, title, body, visible);
        } else {
            notice(session, id);
            data.update("UPDATE campus_notice SET category=?,title=?,body=?,visible=? WHERE notice_id=?", category, title, body, visible, id);
        }
        semesters.audit(session, "SAVE_NOTICE", "CAMPUS_NOTICE", id);
        return notice(session, id);
    }

    AcademicData.Page rounds(AuthService.Session session, AcademicData.ListRequest paging) {
        auth.require(session, session.role(), false);
        return data.page(AWARD_ROUNDS, paging, "1=1");
    }

    @Transactional
    public Map<String, Object> saveRound(AuthService.Session session, Long id, Input input) {
        semesters.begin(session, "ADMIN");
        long term = input.id("termId");
        semesters.regularTerm(term);
        String category = input.text("category", "项目类别", 12);
        if (!AWARD_TYPES.contains(category)) throw ApiError.bad("请选择有效的项目类别。");
        String title = input.text("title", "项目名称", 120);
        String description = input.text("description", "申报说明", 3000);
        var opens = EnrollmentWorkflow.instant(input, "opensAt");
        var closes = EnrollmentWorkflow.instant(input, "closesAt");
        if (opens == null || closes == null || !opens.isBefore(closes)) throw ApiError.bad("请填写有效的申报时段。");
        boolean closed = input.bool("closed", "申报状态");
        if (id == null) {
            id = accounts.insert("""
                    INSERT INTO award_round(term_id,category,title,description,opens_at,closes_at,closed) VALUES (?,?,?,?,?,?,?)
                    """, term, category, title, description, opens, closes, closed);
        } else {
            var before = round(id);
            if (accounts.exists("SELECT COUNT(*) FROM award_application WHERE round_id=?", id)
                    && (!before.get("termId").equals(Long.toString(term)) || !before.get("category").equals(category))) {
                throw ApiError.conflict("ROUND_IN_USE", "已有申请的项目不能变更学期或类别。");
            }
            data.update("""
                    UPDATE award_round SET term_id=?,category=?,title=?,description=?,opens_at=?,closes_at=?,closed=? WHERE round_id=?
                    """, term, category, title, description, opens, closes, closed, id);
        }
        semesters.audit(session, "SAVE_AWARD_ROUND", "AWARD_ROUND", id);
        return round(id);
    }

    AcademicData.Page applications(AuthService.Session session, AcademicData.ListRequest paging) {
        return switch (session.role()) {
            case "ADMIN" -> {
                auth.require(session, "ADMIN", false);
                yield data.page(AWARD_APPLICATIONS, paging, "1=1");
            }
            case "STUDENT" -> {
                auth.require(session, "STUDENT", false);
                yield data.page(AWARD_APPLICATIONS, paging, "s.account_id=?", session.id());
            }
            default -> throw ApiError.denied();
        };
    }

    @Transactional
    public Map<String, Object> apply(AuthService.Session session, Input input) {
        semesters.begin(session, "STUDENT");
        long roundId = input.id("roundId");
        var round = round(roundId);
        if (!accounts.exists("""
                SELECT COUNT(*) FROM award_round WHERE round_id=? AND closed=0
                    AND opens_at<=UTC_TIMESTAMP(6) AND UTC_TIMESTAMP(6)<closes_at
                """, roundId)) throw ApiError.conflict("AWARD_CLOSED", "该项目当前未开放申报。");
        var student = data.one("SELECT sno,hometown,honors FROM student WHERE account_id=?", session.id());
        if (!"HONOR".equals(round.get("category")) && (student.get("hometown") == null || student.get("honors") == null)) {
            throw ApiError.conflict("AWARD_PROFILE_REQUIRED", "请先在「我的资料」补充籍贯和获奖经历并通过审核。没有奖项可填写「无」。");
        }
        long id = accounts.insert("""
                INSERT INTO award_application(round_id,sno,hometown_snapshot,honors_snapshot,statement) VALUES (?,?,?,?,?)
                """, roundId, student.get("sno"), student.get("hometown"), student.get("honors"), input.text("statement", "申请说明", 2000));
        semesters.audit(session, "APPLY_AWARD", "AWARD_APPLICATION", id);
        return application(id);
    }

    @Transactional
    public Map<String, Object> review(AuthService.Session session, long id, Input input) {
        semesters.begin(session, "ADMIN");
        EnrollmentWorkflow.requirePending(application(id));
        String status = EnrollmentWorkflow.decision(input);
        data.update("""
                UPDATE award_application SET status=?,review_note=?,reviewed_at=UTC_TIMESTAMP(6) WHERE application_id=?
                """, status, input.optional("note", "审核意见", 500), id);
        semesters.audit(session, "REVIEW_AWARD", "AWARD_APPLICATION", id);
        return application(id);
    }

    private Map<String, Object> round(long id) {
        return data.one(AWARD_ROUNDS.sql + " WHERE r.round_id=?", id);
    }

    private Map<String, Object> application(long id) {
        return data.one(AWARD_APPLICATIONS.sql + " WHERE a.application_id=?", id);
    }
}
