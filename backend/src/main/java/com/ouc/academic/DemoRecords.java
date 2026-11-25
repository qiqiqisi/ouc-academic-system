package com.ouc.academic;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DemoRecords {
    static final String FIRST_ACCOUNT = "demo.teacher01";
    private final Accounts accounts;
    private final AcademicData data;
    private final Credentials credentials;

    DemoRecords(Accounts accounts, AcademicData data, Credentials credentials) {
        this.accounts = accounts;
        this.data = data;
        this.credentials = credentials;
    }

    @Transactional
    public boolean seed(String initialPassword) {
        accounts.lockAnchor();
        if (accounts.exists("SELECT COUNT(*) FROM sys_account WHERE username=?", FIRST_ACCOUNT)) return false;
        long computer = department("计算机学院");
        long biology = department("生物学院");
        long marine = department("海洋科学学院");
        long[] departments = {computer, biology, marine};
        String[] majors = {"计算机", "生物科学", "海洋科学"};
        long[] teachers = new long[6];
        long[] classes = new long[6];
        for (int index = 0; index < 6; index++) {
            long dept = departments[index / 2];
            long account = account("demo.teacher%02d".formatted(index + 1), initialPassword, "TEACHER");
            teachers[index] = accounts.insert("INSERT INTO teacher(tname,department_id,account_id) VALUES (?,?,?)",
                    "合成教师" + "甲乙丙丁戊己".charAt(index), dept, account);
            classes[index] = accounts.insert("INSERT INTO academic_class(class_name,enrollment_year,department_id) VALUES (?,?,?)",
                    majors[index / 2] + (index % 2 + 1) + "班（演示）", LocalDate.now().getYear() - 1, dept);
        }
        for (int index = 0; index < 18; index++) {
            long account = account("demo.student%02d".formatted(index + 1), initialPassword, "STUDENT");
            data.update("""
                    INSERT INTO student(sno,sname,ssex,sage,class_id,account_id,hometown,honors) VALUES (?,?,?,?,?,?,?,?)
                    """, 910000001 + index, "合成学生%02d".formatted(index + 1), index % 2, 19 + index % 3,
                    classes[index / 3], account, index == 0 ? "山东青岛（演示）" : null,
                    index == 0 ? "课程实验优秀小组（演示）" : null);
        }

        String[] courses = {"数据库系统", "数据结构", "软件工程实践", "生物信息导论", "海洋生态学", "科学计算基础"};
        int[] credits = {3, 4, 2, 3, 3, 2};
        for (int index = 0; index < courses.length; index++) {
            data.update("INSERT INTO course(cno,cname,cpno,ccredit) VALUES (?,?,?,?)",
                    920000001 + index, courses[index], index == 2 ? 920000002 : null, credits[index]);
            long department = index < 3 ? computer : index == 3 ? biology : marine;
            data.update("INSERT INTO course_department(cno,department_id) VALUES (?,?)", 920000001 + index, department);
            if (index == 5) data.update("INSERT INTO course_department(cno,department_id) VALUES (?,?)", 920000001 + index, computer);
        }
        var now = LocalDateTime.now(ZoneOffset.UTC).withNano(0);
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        int year = today.getYear() - (today.getMonthValue() == 1 ? 1 : 0);
        LocalDate start = today.getMonthValue() >= 8 || today.getMonthValue() == 1
                ? LocalDate.of(year, 8, 1) : LocalDate.of(year, 2, 1);
        long activeTerm = 0;
        long pendingOffering = 0;
        for (int offset = 2; offset >= 0; offset--) {
            LocalDate termStart = start.minusMonths(offset * 6L);
            String name = termStart.getYear() + (termStart.getMonthValue() == 8 ? " 秋季学期" : " 春季学期");
            long term = accounts.insert("""
                    INSERT INTO academic_term(name,starts_on,ends_on,opens_at,closes_at) VALUES (?,?,?,?,?)
                    """, name, termStart, termStart.plusMonths(6).minusDays(1),
                    offset == 0 ? now.minusDays(1) : null, offset == 0 ? now.plusDays(10) : null);
            for (int index = 0; index < courses.length; index++) {
                long offering = accounts.insert("INSERT INTO course_offering(term_id,cno,section,credits) VALUES (?,?,?,?)",
                        term, 920000001 + index, "01", credits[index]);
                data.update("INSERT INTO offering_teacher VALUES (?,?)", offering, teachers[index]);
                data.update("INSERT INTO teaching_slot VALUES (?,?,?,?,?)",
                        offering, 1 + index % 5, 480 + 120 * (index / 5), 580 + 120 * (index / 5), "演示教学楼 " + (201 + index));
                for (int person = 0; person < 18; person++) {
                    if (Math.floorMod(person + index + offset, 3) != 0 || offset == 0 && person == 0 && index == 0
                            || offset == 2 && index == 2) continue;
                    long sno = 910000001L + person;
                    var decisionAt = termStart.atStartOfDay().plusDays(1).minusHours(8);
                    data.update("""
                            INSERT INTO section_request(sno,offering_id,status,requested_at,decided_at) VALUES (?,?,'APPROVED',?,?)
                            """, sno, offering, decisionAt.minusHours(12), decisionAt);
                    data.update("INSERT INTO section_enrollment(sno,offering_id,grade) VALUES (?,?,?)",
                            sno, offering, offset == 0 ? null : 72 + (person * 3 + index * 5 + offset) % 27);
                }
                if (offset == 0 && index == 0) pendingOffering = offering;
            }
            if (offset == 0) activeTerm = term;
        }
        data.update("INSERT INTO section_request(sno,offering_id) VALUES (?,?)", 910000001L, pendingOffering);
        data.update("INSERT INTO section_request(sno,offering_id,status,decided_at) VALUES (?,?,'REJECTED',UTC_TIMESTAMP(6))",
                910000017L, pendingOffering);
        data.update("INSERT INTO section_request(sno,offering_id,status,decided_at) VALUES (?,?,'WITHDRAWN',UTC_TIMESTAMP(6))",
                910000018L, pendingOffering);
        notice("NOTICE", "往学期成绩查询已开放", "可在「我的课程与成绩」选择历史学期查询成绩与学分。", now.minusMonths(5));
        notice("PUBLIC", "上一学期荣誉评选结果公示", "本条为课程演示公示。正式结果通过个人申报记录查看。", now.minusMonths(3));
        notice("SPORTS", "校运会报名与检录安排", "演示活动。请各班汇总报名信息，参赛人员提前到田径场检录。", now.minusDays(7));
        notice("AWARD", "本学期奖学金与助学金申报", "请在评奖评优页面查阅申报期限。申报前请核对已审核通过的籍贯与获奖经历。", now.minusDays(2));
        notice("ENROLLMENT", "本学期选课已开放", "请先核对教学班上课时间。未审核申请可在处理前撤回。", now.minusDays(1));
        round(activeTerm, "SCHOLARSHIP", "综合表现奖学金（演示）", now.minusDays(1), now.plusDays(10));
        round(activeTerm, "AID", "学习支持助学金（演示）", now.plusDays(2), now.plusDays(14));
        long round = round(activeTerm, "HONOR", "优秀学习小组成员（演示）", now.minusDays(21), now.minusDays(15));
        data.update("""
                INSERT INTO award_application(round_id,sno,statement,status,review_note,submitted_at,reviewed_at)
                VALUES (?,?,'完成小组实践任务。','APPROVED','演示审核通过',?,?)
                """, round, 910000003L, now.minusDays(20), now.minusDays(14));
        accounts.audit(null, "SEED_DEMO", "ACADEMIC_TERM", Long.toString(activeTerm), true, null);
        return true;
    }

    private long account(String username, String password, String role) {
        long id = accounts.create(username, credentials.hash(password, false));
        accounts.setKind(id, role);
        accounts.addRole(id, role);
        return id;
    }

    private long department(String name) {
        if (!accounts.exists("SELECT COUNT(*) FROM department WHERE name=?", name)) {
            return accounts.insert("INSERT INTO department(name) VALUES (?)", name);
        }
        return ((Number) data.one("SELECT department_id id FROM department WHERE name=?", name).get("id")).longValue();
    }

    private void notice(String category, String title, String body, LocalDateTime time) {
        data.update("INSERT INTO campus_notice(category,title,body,published_at) VALUES (?,?,?,?)", category, title, body, time);
    }

    private long round(long term, String category, String title, LocalDateTime opens, LocalDateTime closes) {
        return accounts.insert("INSERT INTO award_round(term_id,category,title,description,opens_at,closes_at) VALUES (?,?,?,?,?,?)",
                term, category, title, "课程演示项目。请说明申报理由，处理结果在「我的评奖申请」查看。", opens, closes);
    }
}
