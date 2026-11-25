package com.ouc.academic;

import static com.ouc.academic.AcademicData.View.PROFILE_REQUESTS;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProfileReviews {
    private static final int MAX_BYTES = 1024 * 1024;

    private record Subject(String table, String key, String name) {
        static Subject of(String role) {
            return switch (role) {
                case "STUDENT" -> new Subject("student", "sno", "sname");
                case "TEACHER" -> new Subject("teacher", "teacher_id", "tname");
                default -> throw ApiError.denied();
            };
        }
    }

    private final AcademicData data;
    private final Accounts accounts;
    private final AuthService auth;
    private final SemesterRecords semesters;

    ProfileReviews(AcademicData data, Accounts accounts, AuthService auth, SemesterRecords semesters) {
        this.data = data;
        this.accounts = accounts;
        this.auth = auth;
        this.semesters = semesters;
    }

    AcademicData.Page list(AuthService.Session session, AcademicData.ListRequest paging) {
        auth.require(session, session.role(), false);
        if ("ADMIN".equals(session.role())) return data.page(PROFILE_REQUESTS, paging, "1=1");
        Subject subject = Subject.of(session.role());
        return data.page(PROFILE_REQUESTS, paging, "r.account_id=? AND r." + subject.key() +
                "=(SELECT " + subject.key() + " FROM " + subject.table() + " WHERE account_id=?)", session.id(), session.id());
    }

    @Transactional
    public Map<String, Object> submit(AuthService.Session session, Input input) {
        Subject subject = Subject.of(session.role());
        auth.require(session, session.role(), false);
        String action = input.text("photoAction", "照片操作", 7);
        byte[] photo = switch (action) {
            case "KEEP", "REMOVE" -> null;
            case "REPLACE" -> photo(input);
            default -> throw ApiError.bad("请选择有效的照片操作。");
        };
        semesters.begin(session, session.role());
        if (accounts.exists("SELECT COUNT(*) FROM profile_request WHERE account_id=? AND pending_slot=1", session.id())) {
            throw ApiError.conflict("REQUEST_PENDING", "已有个人信息申请正在审核。");
        }
        boolean student = "STUDENT".equals(session.role());
        var person = data.one("SELECT " + subject.key() + " personId," + subject.name() + " personName" +
                (student ? ",ssex,sage" : "") + " FROM " + subject.table() + " WHERE account_id=?", session.id());
        Object sex = student && input.data().has("sex") ? input.integer("sex", "性别编码", 0, 1) : person.get("ssex");
        Object age = student && input.data().has("age") ? input.integer("age", "年龄", 0, 120) : person.get("sage");
        long id = accounts.insert("""
                INSERT INTO profile_request(account_id,sno,teacher_id,previous_name,proposed_name,previous_sex,previous_age,
                    proposed_sex,proposed_age,hometown,honors,photo_action,photo)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, session.id(), student ? person.get("personId") : null, student ? null : person.get("personId"), person.get("personName"),
                input.text("name", "姓名", 50), person.get("ssex"), person.get("sage"), sex, age, input.optional("hometown", "籍贯", 80),
                input.optional("honors", "获奖经历", 2000), action, photo);
        semesters.audit(session, "REQUEST_PROFILE_CHANGE", "PROFILE_REQUEST", id);
        return details(id);
    }

    @Transactional
    public Map<String, Object> review(AuthService.Session session, long id, Input input) {
        semesters.begin(session, "ADMIN");
        var row = details(id);
        EnrollmentWorkflow.requirePending(row);
        String status = EnrollmentWorkflow.decision(input);
        String note = input.optional("note", "审核意见", 500);
        if ("APPROVED".equals(status)) {
            boolean student = row.get("sno") != null;
            Subject subject = Subject.of(student ? "STUDENT" : "TEACHER");
            long person = Long.parseLong((String) row.get(student ? "sno" : "teacherId"));
            long account = Long.parseLong((String) row.get("accountId"));
            var confirmed = data.one("SELECT " + subject.name() + " personName" + (student ? ",ssex,sage" : "") +
                    " FROM " + subject.table() + " WHERE " + subject.key() + "=?", person);
            if (!accounts.exists("SELECT COUNT(*) FROM " + subject.table() + " WHERE " + subject.key() +
                    "=? AND account_id=?", person, account)
                    || !java.util.Objects.equals(confirmed.get("personName"), row.get("previousName"))
                    || !java.util.Objects.equals(confirmed.get("ssex"), row.get("previousSex"))
                    || !java.util.Objects.equals(confirmed.get("sage"), row.get("previousAge"))) {
                throw ApiError.conflict("PROFILE_CHANGED", "档案绑定或基础资料已变化，请拒绝此申请并请申请人重新提交。");
            }
            data.update("""
                    UPDATE %s p JOIN profile_request r ON r.request_id=?
                    SET p.%s=r.proposed_name,p.hometown=r.hometown,p.honors=r.honors,%s
                        p.photo=CASE r.photo_action WHEN 'REPLACE' THEN r.photo WHEN 'REMOVE' THEN NULL ELSE p.photo END
                    WHERE p.%s=?
                    """.formatted(subject.table(), subject.name(), student ? "p.ssex=r.proposed_sex,p.sage=r.proposed_age," : "",
                    subject.key()), id, person);
        }
        data.update("""
                UPDATE profile_request SET status=?,review_note=?,reviewed_at=UTC_TIMESTAMP(6),photo=NULL WHERE request_id=?
                """, status, note, id);
        semesters.audit(session, "REVIEW_PROFILE_CHANGE", "PROFILE_REQUEST", id);
        return details(id);
    }

    byte[] approvedPhoto(AuthService.Session session) {
        Subject subject = Subject.of(session.role());
        auth.require(session, session.role(), false);
        return photoBytes("SELECT photo FROM " + subject.table() + " WHERE account_id=?", session.id());
    }

    byte[] proposedPhoto(AuthService.Session session, long id) {
        auth.require(session, "ADMIN", false);
        return photoBytes("SELECT photo FROM profile_request WHERE request_id=? AND status='PENDING'", id);
    }

    private byte[] photoBytes(String sql, long id) {
        var rows = data.query(sql, (rs, index) -> rs.getBytes(1), id);
        if (rows.isEmpty() || rows.get(0) == null) throw ApiError.missing();
        return rows.get(0);
    }

    private Map<String, Object> details(long id) {
        return data.one(PROFILE_REQUESTS.sql + " WHERE r.request_id=?", id);
    }

    private static byte[] photo(Input input) {
        var error = ApiError.bad("请上传有效的 JPEG 或 PNG 照片，最大 1 MB，边长最多 2000 像素。");
        var encoded = input.data().path("photo");
        if (!encoded.isTextual() || encoded.textValue().length() > (MAX_BYTES + 2) / 3 * 4) throw error;
        try {
            byte[] original = Base64.getDecoder().decode(encoded.textValue());
            if (original.length > MAX_BYTES) throw error;
            try (var stream = new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(original))) {
                var formats = ImageIO.getImageReaders(stream);
                if (!formats.hasNext()) throw error;
                var reader = formats.next();
                try {
                    if (!java.util.List.of("JPEG", "PNG").contains(reader.getFormatName().toUpperCase(java.util.Locale.ROOT))) {
                        throw error;
                    }
                    reader.setInput(stream, true, true);
                    if (reader.getWidth(0) > 2000 || reader.getHeight(0) > 2000) throw error;
                    var source = reader.read(0);
                    double scale = Math.min(1, 512.0 / Math.max(source.getWidth(), source.getHeight()));
                    var output = new BufferedImage(Math.max(1, (int)(source.getWidth()*scale)),
                            Math.max(1, (int)(source.getHeight()*scale)), BufferedImage.TYPE_INT_RGB);
                    var graphics = output.createGraphics();
                    try {
                        graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                                java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                        graphics.drawImage(source, 0, 0, output.getWidth(), output.getHeight(), java.awt.Color.WHITE, null);
                    } finally { graphics.dispose(); }
                    var bytes = new ByteArrayOutputStream();
                    if (!ImageIO.write(output, "JPEG", bytes)) throw error;
                    return bytes.toByteArray();
                } finally { reader.dispose(); }
            }
        } catch (IOException | IllegalArgumentException ignored) {
            throw error;
        }
    }
}
