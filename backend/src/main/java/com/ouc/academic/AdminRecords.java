package com.ouc.academic;

import static com.ouc.academic.AcademicData.View.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AdminRecords {
    private static final ZoneId AUDIT_ZONE = ZoneId.of("Asia/Shanghai");
    private final Accounts accounts;
    private final AcademicData data;
    private final AuthService auth;
    private final Credentials credentials;
    AdminRecords(Accounts accounts, AcademicData data, AuthService auth, Credentials credentials) {
        this.accounts = accounts;
        this.data = data;
        this.auth = auth;
        this.credentials = credentials;
    }

    Map<String, Object> dashboard(AuthService.Session session) {
        auth.require(session, "ADMIN", false);
        return data.one("""
                SELECT (SELECT COUNT(*) FROM student) students,(SELECT COUNT(*) FROM teacher) teachers,
                       (SELECT COUNT(*) FROM academic_class) classes,(SELECT COUNT(*) FROM course) courses,
                       COUNT(*) enrollments,COUNT(grade) graded,ROUND(AVG(grade),2) averageGrade FROM section_enrollment
                """);
    }

    AcademicData.Page list(AuthService.Session session, AcademicData.View view, AcademicData.ListRequest request,
                           String action, String outcome, String from, String to, String classId, boolean free) {
        auth.require(session, "ADMIN", false);
        if (view == AUDIT) {
            var start = Input.date(from);
            var end = Input.date(to);
            if (action.length() > 80 || !List.of("", "SUCCESS", "FAILURE").contains(outcome)
                    || start != null && end != null && start.isAfter(end)) throw ApiError.bad("请检查审计筛选条件。");
            var parameters = new ArrayList<>();
            var filter = new StringBuilder("1=1");
            if (!action.isBlank()) { filter.append(" AND l.action=?"); parameters.add(action); }
            if (!outcome.isBlank()) { filter.append(" AND l.outcome=?"); parameters.add(outcome); }
            if (start != null) { filter.append(" AND l.created_at>=?"); parameters.add(auditMidnight(start)); }
            if (end != null) { filter.append(" AND l.created_at<?"); parameters.add(auditMidnight(end.plusDays(1))); }
            return data.page(view, request, filter.toString(), parameters.toArray());
        }
        if (view == STUDENTS && !classId.isBlank()) {
            return data.page(view, request, "s.class_id=?", Input.parseId(classId, "班级"));
        }
        if (view == ACCOUNTS && free) return data.page(view, request, "a.status='ACTIVE' AND a.profile_kind='NONE'");
        return data.page(view, request, "1=1");
    }

    Map<String, Object> detail(AuthService.Session session, AcademicData.View view, long id) {
        auth.require(session, "ADMIN", false);
        return detail(view, id);
    }

    private Map<String, Object> detail(AcademicData.View view, long id) {
        var row = data.one(view.sql + " WHERE " + view.key + "=?", id);
        if (view == COURSES) {
            row.put("departmentChoices", data.query("""
                    SELECT d.department_id,d.name FROM course_department cd JOIN department d USING(department_id)
                    WHERE cd.cno=? ORDER BY d.department_id
                    """, (rs, index) -> Map.of("id", rs.getString(1), "label", rs.getString(2)), id));
        }
        return row;
    }

    private java.time.LocalDateTime auditMidnight(LocalDate date) {
        return date.atStartOfDay(AUDIT_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    @Transactional
    public Map<String, Object> create(AuthService.Session session, AcademicData.View view, Input input) {
        begin(session);
        long id = switch (view) {
            case DEPARTMENTS -> accounts.insert("INSERT INTO department(name) VALUES (?)", input.text("name", "学院名称", 50));
            case CLASSES -> accounts.insert("INSERT INTO academic_class(class_name,enrollment_year,department_id) VALUES (?,?,?)",
                    input.text("className", "班级名称", 80), input.integer("enrollmentYear", "入学年份", 1900, 2100), input.id("departmentId"));
            case COURSES -> {
                long cno = input.numberId("cno", "课程号");
                Long prerequisite = prerequisite(input, cno);
                data.update("INSERT INTO course(cno,cname,cpno,ccredit) VALUES (?,?,?,?)", cno,
                        input.text("cname", "课程名称", 100), prerequisite, credit(input));
                assignDepartments(cno, input);
                yield cno;
            }
            case STUDENTS -> {
                long sno = input.numberId("sno", "学号");
                long account = bind(input, "STUDENT");
                data.update("INSERT INTO student(sno,sname,ssex,sage,class_id,account_id) VALUES (?,?,?,?,?,?)",
                        sno, input.text("sname", "姓名", 50), input.integer("ssex", "性别编码", 0, 1),
                        input.integer("sage", "年龄", 0, 120), input.id("classId"), account);
                yield sno;
            }
            case TEACHERS -> {
                long account = bind(input, "TEACHER");
                yield accounts.insert("INSERT INTO teacher(tname,department_id,account_id) VALUES (?,?,?)",
                        input.text("tname", "姓名", 50), input.id("departmentId"), account);
            }
            case ACCOUNTS -> {
                var roles = roles(input);
                if (roles.stream().anyMatch(role -> !"ADMIN".equals(role))) {
                    throw ApiError.bad("请通过学生或教师档案分配对应的角色。");
                }
                long account = createAccount(input, roles.contains("ADMIN"));
                roles.forEach(role -> accounts.addRole(account, role));
                yield account;
            }
            default -> throw ApiError.missing();
        };
        audit(session, "CREATE_" + view.name(), view.name(), Long.toString(id));
        return detail(view, id);
    }

    @Transactional
    public Map<String, Object> update(AuthService.Session session, AcademicData.View view, long id, Input input) {
        begin(session);
        detail(view, id);
        switch (view) {
            case DEPARTMENTS -> data.update("UPDATE department SET name=? WHERE department_id=?", input.text("name", "学院名称", 50), id);
            case CLASSES -> data.update("UPDATE academic_class SET class_name=?,enrollment_year=?,department_id=? WHERE class_id=?",
                    input.text("className", "班级名称", 80), input.integer("enrollmentYear", "入学年份", 1900, 2100), input.id("departmentId"), id);
            case COURSES -> {
                data.update("UPDATE course SET cname=?,cpno=?,ccredit=? WHERE cno=?",
                        input.text("cname", "课程名称", 100), prerequisite(input, id), credit(input), id);
                if (input.data().has("departmentIds")) assignDepartments(id, input);
            }
            case STUDENTS -> data.update("UPDATE student SET sname=?,ssex=?,sage=?,class_id=? WHERE sno=?",
                    input.text("sname", "姓名", 50), input.integer("ssex", "性别编码", 0, 1),
                    input.integer("sage", "年龄", 0, 120), input.id("classId"), id);
            case TEACHERS -> data.update("UPDATE teacher SET tname=?,department_id=? WHERE teacher_id=?",
                    input.text("tname", "姓名", 50), input.id("departmentId"), id);
            default -> throw ApiError.missing();
        }
        audit(session, "UPDATE_" + view.name(), view.name(), Long.toString(id));
        return detail(view, id);
    }

    @Transactional
    public void delete(AuthService.Session session, AcademicData.View view, long id) {
        begin(session);
        var row = detail(view, id);
        switch (view) {
            case DEPARTMENTS -> {
                reference("SELECT COUNT(*) FROM academic_class WHERE department_id=?", id, "该学院仍有班级。");
                reference("SELECT COUNT(*) FROM teacher WHERE department_id=?", id, "该学院仍有教师。");
                reference("SELECT COUNT(*) FROM course_department WHERE department_id=?", id, "该学院仍关联课程。");
                data.update("DELETE FROM department WHERE department_id=?", id);
            }
            case CLASSES -> {
                reference("SELECT COUNT(*) FROM student WHERE class_id=?", id, "仍有学生属于该班，请先调整学生班级。");
                data.update("DELETE FROM academic_class WHERE class_id=?", id);
            }
            case COURSES -> {
                reference("SELECT COUNT(*) FROM course WHERE cpno=?", id, "该课程仍是其他课程的先修课，请先调整先修关系。");
                reference("SELECT COUNT(*) FROM course_offering WHERE cno=?", id, "该课程仍有学期教学班，请先处理开课记录。");
                data.update("DELETE FROM course_department WHERE cno=?", id);
                data.update("DELETE FROM course WHERE cno=?", id);
            }
            case STUDENTS -> {
                reference("SELECT COUNT(*) FROM section_enrollment WHERE sno=?", id, "该学生仍有选课记录，请先处理选课。");
                reference("SELECT COUNT(*) FROM section_request WHERE sno=?", id, "该学生有选课申请记录，系统会保留申请历史。");
                data.update("DELETE FROM student WHERE sno=?", id);
                unlink(Long.parseLong((String) row.get("accountId")), "STUDENT");
            }
            case TEACHERS -> {
                reference("SELECT COUNT(*) FROM offering_teacher WHERE teacher_id=?", id, "该教师仍有授课分配，请先解除分配。");
                data.update("DELETE FROM teacher WHERE teacher_id=?", id);
                unlink(Long.parseLong((String) row.get("accountId")), "TEACHER");
            }
            default -> throw ApiError.missing();
        }
        audit(session, "DELETE_" + view.name(), view.name(), Long.toString(id));
    }

    private void assignDepartments(long cno, Input input) {
        var nodes = input.data().path("departmentIds");
        if (!nodes.isArray() || nodes.isEmpty() || nodes.size() > 20) {
            throw ApiError.bad("每门课程请选择 1 至 20 个所属学院。");
        }
        Set<Long> ids = new LinkedHashSet<>();
        nodes.forEach(node -> ids.add(Input.idValue(node, "学院编号")));
        data.update("DELETE FROM course_department WHERE cno=?", cno);
        for (long id : ids) data.update("INSERT INTO course_department(cno,department_id) VALUES (?,?)", cno, id);
    }

    @Transactional
    public void removeEnrollment(AuthService.Session session, long sno, long cno) {
        begin(session);
        if (data.update("DELETE FROM section_enrollment WHERE sno=? AND offering_id=?", sno, cno) == 0) throw ApiError.missing();
        audit(session, "DELETE_ENROLLMENT", "ENROLLMENTS", sno + "/" + cno);
    }

    @Transactional
    public Map<String, Object> roles(AuthService.Session session, long id, Input input) {
        begin(session);
        var account = requireAccount(id);
        var next = roles(input);
        var previous = accounts.roles(id);
        if (next.stream().anyMatch(role -> !role.equals("ADMIN") && !hasProfile(account, role))) {
            throw ApiError.conflict("PROFILE_CONFLICT", "授予教师或学生角色前，请绑定对应档案。");
        }
        if (!Set.copyOf(previous).equals(next)) {
            var before = Set.copyOf(previous);
            previous.stream().filter(role -> !next.contains(role)).forEach(role -> accounts.removeRole(id, role));
            next.stream().filter(role -> !before.contains(role)).forEach(role -> accounts.addRole(id, role));
            if (previous.contains("ADMIN") && !next.contains("ADMIN")) protectAdmin();
            if (!previous.contains("ADMIN") && next.contains("ADMIN")) {
                data.update("UPDATE sys_account SET must_change_password=1 WHERE account_id=?", id);
            }
            accounts.version(id);
            audit(session, "ASSIGN_ROLES", "ACCOUNTS", Long.toString(id));
        }
        return detail(ACCOUNTS, id);
    }

    @Transactional
    public Map<String, Object> profile(AuthService.Session session, long id, Input input) {
        begin(session);
        String kind = input.text("kind", "档案类型", 7);
        if (!List.of("NONE", "STUDENT", "TEACHER").contains(kind)) throw ApiError.bad("请选择支持的档案类型。");
        if ("NONE".equals(kind)) {
            var source = requireAccount(id);
            if ("NONE".equals(source.kind())) return detail(ACCOUNTS, id);
            long replacement = input.id("replacementAccountId");
            move(source.kind(), id, replacement);
        } else {
            long profileId = input.id("profileId");
            var source = data.one(("STUDENT".equals(kind)
                    ? "SELECT account_id accountId FROM student WHERE sno=?"
                    : "SELECT account_id accountId FROM teacher WHERE teacher_id=?"), profileId);
            long sourceId = ((Number) source.get("accountId")).longValue();
            if (sourceId != id) move(kind, sourceId, id);
        }
        audit(session, "BIND_PROFILE", "ACCOUNTS", Long.toString(id));
        return detail(ACCOUNTS, id);
    }

    @Transactional
    public void status(AuthService.Session session, long id, Input input) {
        begin(session);
        var account = requireAccount(id);
        String status = input.text("status", "状态", 8);
        if (!List.of("ACTIVE", "DISABLED").contains(status)) throw ApiError.bad("请选择有效的账号状态。");
        if (status.equals(account.status())) return;
        data.update("UPDATE sys_account SET status=?,auth_version=auth_version+1 WHERE account_id=?", status, id);
        if ("DISABLED".equals(status) && accounts.roles(id).contains("ADMIN")) protectAdmin();
        audit(session, "CHANGE_ACCOUNT_STATUS", "ACCOUNTS", Long.toString(id));
    }

    @Transactional
    public void reset(AuthService.Session session, long id, Input input) {
        begin(session);
        var account = requireAccount(id);
        String password = input.password("temporaryPassword");
        if (credentials.matches(password, account.hash())) throw ApiError.bad("临时密码须与原密码不同。");
        String hash = credentials.hash(password, accounts.roles(id).contains("ADMIN"));
        data.update("""
                UPDATE sys_account SET password_hash=?,must_change_password=1,auth_version=auth_version+1,
                failed_login_count=0,locked_until=NULL WHERE account_id=?
                """, hash, id);
        audit(session, "RESET_PASSWORD", "ACCOUNTS", Long.toString(id));
    }

    private void begin(AuthService.Session session) {
        accounts.lockAnchor();
        auth.require(session, "ADMIN", true);
    }

    private Long prerequisite(Input input, long course) {
        var candidate = input.data().path("cpno");
        if (candidate.isMissingNode() || candidate.isNull()) return null;
        long first = input.numberId("cpno", "先修课程号");
        Long next = first;
        var visited = new HashSet<Long>();
        visited.add(course);
        while (next != null) {
            if (!visited.add(next)) throw ApiError.conflict("PREREQUISITE_CYCLE", "这项调整会形成先修课程循环。");
            var values = data.query("SELECT cpno FROM course WHERE cno=? FOR UPDATE",
                    (rs, row) -> rs.getObject("cpno", Long.class), next);
            if (values.isEmpty()) throw ApiError.bad("先修课程不存在。");
            next = values.get(0);
        }
        return first;
    }

    private BigDecimal credit(Input input) { return input.decimal("ccredit", "学分", 1, "0.1", "99.9", false); }


    private void reference(String sql, long id, String message) {
        if (accounts.exists(sql, id)) throw ApiError.conflict("RESOURCE_REFERENCED", message);
    }

    private long bind(Input input, String kind) {
        var payload = new Input(input.data().path("account"));
        boolean existing = payload.data().hasNonNull("existingAccountId");
        if (existing && (payload.data().has("username") || payload.data().has("temporaryPassword"))) {
            throw ApiError.bad("请选择绑定已有账号或创建新账号。");
        }
        long id = existing ? payload.id("existingAccountId") : createAccount(payload, false);
        var target = requireAccount(id);
        if (!"NONE".equals(target.kind())) throw ApiError.conflict("PROFILE_CONFLICT", "这个账号已绑定档案。");
        if (!"ACTIVE".equals(target.status())) throw ApiError.conflict("PROFILE_CONFLICT", "请选择已启用的账号。");
        accounts.setKind(id, kind);
        if (!accounts.roles(id).contains(kind)) accounts.addRole(id, kind);
        return id;
    }

    private long createAccount(Input input, boolean admin) {
        String username = credentials.username(input.text("username", "账号", 64));
        return accounts.create(username, credentials.hash(input.password("temporaryPassword"), admin));
    }

    private Accounts.Account requireAccount(long id) {
        var account = accounts.byId(id, true);
        if (account == null) throw ApiError.missing();
        return account;
    }

    private Set<String> roles(Input input) {
        var array = input.data().path("roles");
        if (!array.isArray() || array.size() > 3) throw ApiError.bad("请选择有效角色。");
        Set<String> roles = new LinkedHashSet<>();
        for (var item : array) {
            if (!item.isTextual() || !AuthService.ROLES.contains(item.textValue())) throw ApiError.bad("请选择有效角色。");
            roles.add(item.textValue());
        }
        return roles;
    }

    private boolean hasProfile(Accounts.Account account, String role) {
        if (!role.equals(account.kind())) return false;
        return accounts.exists("STUDENT".equals(role)
                ? "SELECT COUNT(*) FROM student WHERE account_id=?"
                : "SELECT COUNT(*) FROM teacher WHERE account_id=?", account.id());
    }

    private void move(String kind, long source, long target) {
        if (source == target) throw ApiError.bad("请选择另一个空闲账号。");
        requireAccount(Math.min(source, target));
        requireAccount(Math.max(source, target));
        var oldAccount = accounts.byId(source, false);
        var newAccount = accounts.byId(target, false);
        if (!hasProfile(oldAccount, kind) || !"NONE".equals(newAccount.kind()) || !"ACTIVE".equals(newAccount.status())) {
            throw ApiError.conflict("PROFILE_CONFLICT", "请选择已启用且未绑定档案的账号。");
        }
        accounts.setKind(target, kind);
        data.update("STUDENT".equals(kind) ? "UPDATE student SET account_id=? WHERE account_id=?"
                : "UPDATE teacher SET account_id=? WHERE account_id=?", target, source);
        if (!accounts.roles(target).contains(kind)) accounts.addRole(target, kind);
        unlink(source, kind);
    }

    private void unlink(long id, String role) {
        accounts.removeRole(id, role);
        accounts.setKind(id, "NONE");
    }

    private void protectAdmin() {
        if (!accounts.anyAdmins(true)) throw ApiError.conflict("LAST_ADMIN", "必须保留至少一位已启用的管理者。");
    }

    private Map<String, Object> enrollment(long sno, long cno) {
        return data.one(ENROLLMENTS.sql + " WHERE sc.sno=? AND o.offering_id=?", sno, cno);
    }
    Map<String, Object> enrollment(AuthService.Session session, long sno, long cno) {
        auth.require(session, "ADMIN", false);
        return enrollment(sno, cno);
    }
    private void audit(AuthService.Session session, String action, String target, String id) {
        accounts.audit(session.id(), action, target, id, true, null);
    }
}
