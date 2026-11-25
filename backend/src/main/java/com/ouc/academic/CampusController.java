package com.ouc.academic;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.function.Function;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class CampusController {
    private final SemesterRecords semesters;
    private final ProfileReviews profiles;
    private final CampusRecords campus;
    private final SecurityEvents events;

    CampusController(SemesterRecords semesters, ProfileReviews profiles, CampusRecords campus, SecurityEvents events) {
        this.semesters = semesters;
        this.profiles = profiles;
        this.campus = campus;
        this.events = events;
    }

    @GetMapping("/campus/terms")
    AcademicData.Page terms(HttpServletRequest req, PageParameters page) {
        return semesters.terms(session(req), page.request("desc"));
    }

    @PostMapping("/admin/terms")
    ResponseEntity<?> createTerm(HttpServletRequest req, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(write(req, "SAVE_TERM", "ACADEMIC_TERM", null,
                s -> semesters.saveTerm(s, null, new Input(body))));
    }

    @PutMapping("/admin/terms/{id}")
    Map<String, Object> updateTerm(HttpServletRequest req, @PathVariable long id, @RequestBody JsonNode body) {
        return write(req, "SAVE_TERM", "ACADEMIC_TERM", id, s -> semesters.saveTerm(s, id, new Input(body)));
    }

    @GetMapping("/admin/offerings")
    AcademicData.Page offerings(HttpServletRequest req, @RequestParam(defaultValue = "") String termId,
                                @RequestParam(defaultValue = "") String teacherId, PageParameters page) {
        return semesters.offerings(session(req), "ADMIN", termId, teacherId, page.request("desc"));
    }

    @GetMapping("/admin/offerings/{id}")
    Map<String, Object> offering(HttpServletRequest req, @PathVariable long id) {
        return semesters.offering(session(req), "ADMIN", id);
    }

    @GetMapping("/teacher/courses/{id}")
    Map<String, Object> taughtOffering(HttpServletRequest req, @PathVariable long id) {
        return semesters.offering(session(req), "TEACHER", id);
    }

    @PostMapping("/admin/offerings")
    ResponseEntity<?> createOffering(HttpServletRequest req, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(write(req, "SAVE_OFFERING", "COURSE_OFFERING", null,
                s -> semesters.saveOffering(s, null, new Input(body))));
    }

    @PutMapping("/admin/offerings/{id}")
    Map<String, Object> updateOffering(HttpServletRequest req, @PathVariable long id, @RequestBody JsonNode body) {
        return write(req, "SAVE_OFFERING", "COURSE_OFFERING", id, s -> semesters.saveOffering(s, id, new Input(body)));
    }

    @DeleteMapping("/admin/offerings/{id}")
    ResponseEntity<Void> removeOffering(HttpServletRequest req, @PathVariable long id) {
        return write(req, "DELETE_OFFERING", "COURSE_OFFERING", id, s -> {
            semesters.removeOffering(s, id);
            return ResponseEntity.noContent().build();
        });
    }

    @GetMapping({"/admin/profile-requests", "/campus/profile-requests"})
    AcademicData.Page profileRequests(HttpServletRequest req, PageParameters page) {
        return profiles.list(session(req), page.request("desc"));
    }

    @PostMapping("/campus/profile-requests")
    ResponseEntity<?> submitProfile(HttpServletRequest req, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(write(req, "REQUEST_PROFILE_CHANGE", "PROFILE_REQUEST", null,
                s -> profiles.submit(s, new Input(body))));
    }

    @PatchMapping("/admin/profile-requests/{id}")
    Map<String, Object> reviewProfile(HttpServletRequest req, @PathVariable long id, @RequestBody JsonNode body) {
        return write(req, "REVIEW_PROFILE_CHANGE", "PROFILE_REQUEST", id, s -> profiles.review(s, id, new Input(body)));
    }

    @GetMapping("/campus/profile-photo")
    ResponseEntity<byte[]> photo(HttpServletRequest req) {
        return image(profiles.approvedPhoto(session(req)));
    }

    @GetMapping("/admin/profile-requests/{id}/photo")
    ResponseEntity<byte[]> proposedPhoto(HttpServletRequest req, @PathVariable long id) {
        return image(profiles.proposedPhoto(session(req), id));
    }

    @GetMapping("/campus/notices")
    AcademicData.Page notices(HttpServletRequest req, @RequestParam(defaultValue = "") String category, PageParameters page) {
        return campus.notices(session(req), false, category, page.request("desc"));
    }

    @GetMapping("/admin/notices")
    AcademicData.Page manageNotices(HttpServletRequest req, @RequestParam(defaultValue = "") String category, PageParameters page) {
        return campus.notices(session(req), true, category, page.request("desc"));
    }

    @GetMapping("/campus/notices/{id}")
    Map<String, Object> notice(HttpServletRequest req, @PathVariable long id) {
        return campus.notice(session(req), id);
    }

    @PostMapping("/admin/notices")
    ResponseEntity<?> createNotice(HttpServletRequest req, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(write(req, "SAVE_NOTICE", "CAMPUS_NOTICE", null,
                s -> campus.saveNotice(s, null, new Input(body))));
    }

    @PutMapping("/admin/notices/{id}")
    Map<String, Object> updateNotice(HttpServletRequest req, @PathVariable long id, @RequestBody JsonNode body) {
        return write(req, "SAVE_NOTICE", "CAMPUS_NOTICE", id, s -> campus.saveNotice(s, id, new Input(body)));
    }

    @GetMapping("/campus/award-rounds")
    AcademicData.Page awardRounds(HttpServletRequest req, PageParameters page) {
        return campus.rounds(session(req), page.request("desc"));
    }

    @PostMapping("/admin/award-rounds")
    ResponseEntity<?> createRound(HttpServletRequest req, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(write(req, "SAVE_AWARD_ROUND", "AWARD_ROUND", null,
                s -> campus.saveRound(s, null, new Input(body))));
    }

    @PutMapping("/admin/award-rounds/{id}")
    Map<String, Object> updateRound(HttpServletRequest req, @PathVariable long id, @RequestBody JsonNode body) {
        return write(req, "SAVE_AWARD_ROUND", "AWARD_ROUND", id, s -> campus.saveRound(s, id, new Input(body)));
    }

    @GetMapping({"/admin/award-applications", "/student/award-applications"})
    AcademicData.Page applications(HttpServletRequest req, PageParameters page) {
        return campus.applications(session(req), page.request("desc"));
    }

    @PostMapping("/student/award-applications")
    ResponseEntity<?> apply(HttpServletRequest req, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(write(req, "APPLY_AWARD", "AWARD_APPLICATION", null,
                s -> campus.apply(s, new Input(body))));
    }

    @PatchMapping("/admin/award-applications/{id}")
    Map<String, Object> reviewAward(HttpServletRequest req, @PathVariable long id, @RequestBody JsonNode body) {
        return write(req, "REVIEW_AWARD", "AWARD_APPLICATION", id, s -> campus.review(s, id, new Input(body)));
    }

    private static ResponseEntity<byte[]> image(byte[] bytes) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG).body(bytes);
    }

    private AuthService.Session session(HttpServletRequest req) {
        return AuthController.session(req);
    }

    private <T> T write(HttpServletRequest req, String action, String target, Long id,
                        Function<AuthService.Session, T> operation) {
        var session = session(req);
        return SecurityEvents.recordFailure(events, session, action, target, id == null ? null : id.toString(),
                () -> operation.apply(session));
    }
}
