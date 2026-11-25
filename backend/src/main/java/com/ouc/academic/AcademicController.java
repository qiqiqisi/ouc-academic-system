package com.ouc.academic;

import static com.ouc.academic.AcademicData.View.*;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
class AdminController {
    private static final Map<String, AcademicData.View> RESOURCES = Map.of("students", STUDENTS, "teachers", TEACHERS,
            "classes", CLASSES, "departments", DEPARTMENTS, "courses", COURSES, "enrollments", ENROLLMENTS, "accounts", ACCOUNTS, "audit-logs", AUDIT);

    private final AdminRecords records;
    private final SecurityEvents events;
    private final EnrollmentWorkflow enrollment;
    AdminController(AdminRecords records, SecurityEvents events, EnrollmentWorkflow enrollment) {
        this.records = records;
        this.events = events;
        this.enrollment = enrollment;
    }

    @GetMapping("/dashboard")
    Map<String, Object> dashboard(HttpServletRequest request) { return records.dashboard(AuthController.session(request)); }

    @GetMapping("/{resource}")
    AcademicData.Page list(HttpServletRequest request, @PathVariable String resource,
                           @RequestParam(defaultValue = "") String action, @RequestParam(defaultValue = "") String outcome,
                           @RequestParam(defaultValue = "") String from, @RequestParam(defaultValue = "") String to,
                           @RequestParam(defaultValue = "") String classId, @RequestParam(defaultValue = "false") boolean free,
                           PageParameters paging) {
        return records.list(AuthController.session(request), view(resource), paging.request(), action, outcome, from, to, classId, free);
    }

    @GetMapping("/{resource}/{id}")
    Map<String, Object> detail(HttpServletRequest request, @PathVariable String resource, @PathVariable String id) {
        return records.detail(AuthController.session(request), entity(resource), Input.parseId(id, "记录编号"));
    }

    @PostMapping("/{resource}")
    ResponseEntity<?> create(HttpServletRequest request, @PathVariable String resource, @RequestBody JsonNode body) {
        var view = view(resource);
        if (view == AUDIT || view == ENROLLMENTS) throw ApiError.missing();
        return write(request, "CREATE_" + view.name(), view.name(), null, session -> {
            var input = new Input(body);
            var row = records.create(session, view, input);
            String id = switch (view) {
                case STUDENTS -> (String) row.get("sno");
                case COURSES -> (String) row.get("cno");
                case TEACHERS -> (String) row.get("teacherId");
                case CLASSES -> (String) row.get("classId");
                case DEPARTMENTS -> (String) row.get("departmentId");
                case ACCOUNTS -> (String) row.get("accountId");
                default -> throw ApiError.missing();
            };
            return ResponseEntity.created(URI.create("/api/admin/" + resource + "/" + id)).body(row);
        });
    }

    @PutMapping("/{resource}/{id}")
    Map<String, Object> update(HttpServletRequest request, @PathVariable String resource, @PathVariable String id,
                               @RequestBody JsonNode body) {
        var view = entity(resource);
        return write(request, "UPDATE_" + view.name(), view.name(), id,
                session -> records.update(session, view, Input.parseId(id, "记录编号"), new Input(body)));
    }

    @DeleteMapping("/{resource}/{id}")
    ResponseEntity<Void> delete(HttpServletRequest request, @PathVariable String resource, @PathVariable String id) {
        var view = entity(resource);
        return write(request, "DELETE_" + view.name(), view.name(), id, session -> {
            records.delete(session, view, Input.parseId(id, "记录编号"));
            return ResponseEntity.noContent().build();
        });
    }

    @GetMapping("/enrollments/{sno}/{offeringId}")
    Map<String, Object> enrollment(HttpServletRequest request, @PathVariable String sno, @PathVariable String offeringId) {
        return records.enrollment(AuthController.session(request), Input.parseId(sno, "学号"), Input.parseId(offeringId, "教学班编号"));
    }

    @PatchMapping("/enrollments/{sno}/{offeringId}")
    Map<String, Object> grade(HttpServletRequest request, @PathVariable String sno, @PathVariable String offeringId, @RequestBody JsonNode body) {
        return write(request, "SET_GRADE", "ENROLLMENTS", sno + "/" + offeringId,
                session -> enrollment.grade(session, "ADMIN", Input.parseId(sno, "学号"), Input.parseId(offeringId, "教学班编号"), new Input(body)));
    }

    @DeleteMapping("/enrollments/{sno}/{offeringId}")
    ResponseEntity<Void> removeEnrollment(HttpServletRequest request, @PathVariable String sno, @PathVariable String offeringId) {
        return write(request, "DELETE_ENROLLMENT", "ENROLLMENTS", sno + "/" + offeringId, session -> {
            records.removeEnrollment(session, Input.parseId(sno, "学号"), Input.parseId(offeringId, "教学班编号"));
            return ResponseEntity.noContent().build();
        });
    }

    @GetMapping("/enrollment-window/{termId}")
    EnrollmentWorkflow.Window window(HttpServletRequest request, @PathVariable long termId) {
        return enrollment.window(AuthController.session(request), "ADMIN", termId);
    }

    @PutMapping("/enrollment-window/{termId}")
    EnrollmentWorkflow.Window window(HttpServletRequest request, @PathVariable long termId, @RequestBody JsonNode body) {
        return write(request, "SET_ENROLLMENT_WINDOW", "ACADEMIC_TERM", Long.toString(termId),
                session -> enrollment.setWindow(session, termId, new Input(body)));
    }

    @GetMapping("/enrollment-requests")
    AcademicData.Page requests(HttpServletRequest request, @RequestParam(defaultValue = "") String status, @RequestParam(defaultValue = "") String termId, PageParameters paging) {
        return enrollment.requests(AuthController.session(request), "ADMIN", null, termId, status, paging.request("desc"));
    }

    @PatchMapping("/enrollment-requests/{id}")
    Map<String, Object> decide(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return write(request, "REVIEW_ENROLLMENT", "ENROLLMENT_REQUEST", id,
                session -> enrollment.decide(session, "ADMIN", Input.parseId(id, "申请编号"), new Input(body)));
    }

    @PutMapping("/accounts/{id}/roles")
    Map<String, Object> roles(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return write(request, "ASSIGN_ROLES", "ACCOUNTS", id,
                session -> records.roles(session, Input.parseId(id, "账号编号"), new Input(body)));
    }

    @PutMapping("/accounts/{id}/profile")
    Map<String, Object> profile(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return write(request, "BIND_PROFILE", "ACCOUNTS", id,
                session -> records.profile(session, Input.parseId(id, "账号编号"), new Input(body)));
    }

    @PatchMapping("/accounts/{id}/status")
    ResponseEntity<Void> status(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return write(request, "CHANGE_ACCOUNT_STATUS", "ACCOUNTS", id, session -> {
            records.status(session, Input.parseId(id, "账号编号"), new Input(body));
            return ResponseEntity.noContent().build();
        });
    }

    @PostMapping("/accounts/{id}/reset-password")
    ResponseEntity<Void> reset(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return write(request, "RESET_PASSWORD", "ACCOUNTS", id, session -> {
            records.reset(session, Input.parseId(id, "账号编号"), new Input(body));
            return ResponseEntity.noContent().build();
        });
    }

    private AcademicData.View entity(String resource) {
        var view = view(resource);
        if (view == ENROLLMENTS || view == AUDIT) throw ApiError.missing();
        return view;
    }

    private AcademicData.View view(String resource) {
        var view = RESOURCES.get(resource);
        if (view == null) throw ApiError.missing();
        return view;
    }

    private <T> T write(HttpServletRequest request, String action, String type, String id,
                        java.util.function.Function<AuthService.Session, T> operation) {
        var session = AuthController.session(request);
        return SecurityEvents.recordFailure(events, session, action, type, id, () -> operation.apply(session));
    }
}

record PageParameters(Integer page, Integer size, String search, String sort, String direction) {
    AcademicData.ListRequest request() { return request("asc"); }
    AcademicData.ListRequest request(String defaultDirection) {
        return new AcademicData.ListRequest(page == null ? 0 : page, size == null ? 20 : size,
                search == null ? "" : search, sort == null ? "" : sort, direction == null ? defaultDirection : direction);
    }
}

@RestController
@RequestMapping("/api/teacher")
class TeacherController {
    private final RoleRecords records;
    private final SecurityEvents events;
    private final EnrollmentWorkflow enrollment;
    TeacherController(RoleRecords records, SecurityEvents events, EnrollmentWorkflow enrollment) {
        this.records = records;
        this.events = events;
        this.enrollment = enrollment;
    }

    @GetMapping("/me")
    Map<String, Object> me(HttpServletRequest request) { return records.teacher(AuthController.session(request)); }

    @GetMapping("/courses")
    AcademicData.Page courses(HttpServletRequest request, @RequestParam(defaultValue = "") String termId, PageParameters paging) {
        return records.teaching(AuthController.session(request), termId, paging.request());
    }

    @GetMapping("/courses/{offeringId}/enrollment-requests")
    AcademicData.Page requests(HttpServletRequest request, @PathVariable String offeringId,
                               @RequestParam(defaultValue = "") String status, @RequestParam(defaultValue = "") String termId, PageParameters paging) {
        var session = AuthController.session(request);
        return SecurityEvents.recordFailure(events, session, "ACCESS_REQUESTS", "COURSE", offeringId,
                () -> enrollment.requests(session, "TEACHER", Input.parseId(offeringId, "教学班编号"), termId, status, paging.request("desc")));
    }

    @GetMapping("/courses/{offeringId}/enrollments")
    AcademicData.Page enrollments(HttpServletRequest request, @PathVariable String offeringId, PageParameters paging) {
        var session = AuthController.session(request);
        return SecurityEvents.recordFailure(events, session, "ACCESS_ENROLLMENTS", "COURSE", offeringId,
                () -> enrollment.teacherEnrollments(session, Input.parseId(offeringId, "教学班编号"), paging.request()));
    }

    @PatchMapping("/enrollment-requests/{id}")
    Map<String, Object> decide(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        var session = AuthController.session(request);
        return SecurityEvents.recordFailure(events, session, "REVIEW_ENROLLMENT", "ENROLLMENT_REQUEST", id,
                () -> enrollment.decide(session, "TEACHER", Input.parseId(id, "申请编号"), new Input(body)));
    }

    @PatchMapping("/courses/{offeringId}/enrollments/{sno}")
    Map<String, Object> grade(HttpServletRequest request, @PathVariable String offeringId, @PathVariable String sno, @RequestBody JsonNode body) {
        var session = AuthController.session(request);
        return SecurityEvents.recordFailure(events, session, "SET_GRADE", "ENROLLMENTS", sno + "/" + offeringId,
                () -> enrollment.grade(session, "TEACHER", Input.parseId(sno, "学号"), Input.parseId(offeringId, "教学班编号"), new Input(body)));
    }
}

@RestController
@RequestMapping("/api/student")
class StudentController {
    private final RoleRecords records;
    private final EnrollmentWorkflow enrollment;
    private final SecurityEvents events;
    StudentController(RoleRecords records, EnrollmentWorkflow enrollment, SecurityEvents events) {
        this.records = records;
        this.enrollment = enrollment;
        this.events = events;
    }

    @GetMapping("/me")
    Map<String, Object> me(HttpServletRequest request) { return records.student(AuthController.session(request)); }

    @GetMapping("/me/class")
    Map<String, Object> myClass(HttpServletRequest request) { return records.studentClass(AuthController.session(request)); }

    @GetMapping("/me/courses")
    AcademicData.Page courses(HttpServletRequest request, @RequestParam(defaultValue = "") String termId, PageParameters paging) {
        return records.studentList(AuthController.session(request), termId, paging.request());
    }

    @GetMapping("/enrollment-window/{termId}")
    EnrollmentWorkflow.Window window(HttpServletRequest request, @PathVariable long termId) {
        return enrollment.window(AuthController.session(request), "STUDENT", termId);
    }

    @GetMapping("/course-catalog")
    AcademicData.Page catalog(HttpServletRequest request, @RequestParam long termId, PageParameters paging) {
        return enrollment.catalog(AuthController.session(request), termId, paging.request());
    }

    @GetMapping("/enrollment-requests")
    AcademicData.Page requests(HttpServletRequest request, @RequestParam(defaultValue = "") String status, @RequestParam(defaultValue = "") String termId, PageParameters paging) {
        return enrollment.requests(AuthController.session(request), "STUDENT", null, termId, status, paging.request("desc"));
    }

    @PostMapping("/enrollment-requests")
    ResponseEntity<?> submit(HttpServletRequest request, @RequestBody JsonNode body) {
        var session = AuthController.session(request);
        var row = SecurityEvents.recordFailure(events, session, "REQUEST_ENROLLMENT", "ENROLLMENT_REQUEST", null,
                () -> enrollment.submit(session, new Input(body)));
        return ResponseEntity.status(201).body(row);
    }
    @PatchMapping("/enrollment-requests/{id}/withdraw")
    Map<String, Object> withdraw(HttpServletRequest request, @PathVariable String id) {
        var session = AuthController.session(request);
        return SecurityEvents.recordFailure(events, session, "WITHDRAW_ENROLLMENT", "SECTION_REQUEST", id,
                () -> enrollment.withdraw(session, Input.parseId(id, "申请编号")));
    }

    @GetMapping("/me/grade-summary")
    Map<String, Object> gradeSummary(HttpServletRequest request, @RequestParam(defaultValue = "") String termId) {
        return records.gradeSummary(AuthController.session(request), termId);
    }
}
