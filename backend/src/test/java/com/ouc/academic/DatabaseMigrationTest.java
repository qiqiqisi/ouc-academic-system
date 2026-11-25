package com.ouc.academic;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import java.sql.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

/** Real MySQL checks and executable design protocols, not production Services. */
class DatabaseMigrationTest {
    static String url, user, password;
    static Flyway flyway;
    static Connection open() throws SQLException { return DriverManager.getConnection(url,user,password); }
    static void sql(Connection c, String statement, Object... values) throws SQLException {
        try (var p=c.prepareStatement(statement)) {
            for(int i=0;i<values.length;i++) p.setObject(i+1,values[i]);
            p.executeUpdate();
        }
    }
    static long number(Connection c, String statement, Object... values) throws SQLException {
        try(var p=c.prepareStatement(statement)) {
            for(int i=0;i<values.length;i++) p.setObject(i+1,values[i]);
            try(var r=p.executeQuery()) { assertTrue(r.next()); return r.getLong(1); }
        }
    }
    static void account(Connection c, long id, String kind) throws SQLException {
        // Deliberately unusable marker, not a real password or login hash.
        sql(c,"INSERT INTO sys_account(account_id,username,password_hash,profile_kind) VALUES (?,?,?,?)",
            id,"fixture-"+id,"$argon2id$unusable-fixture-"+UUID.randomUUID(),kind);
    }
    @BeforeAll static void migrate() throws Exception {
        url=Objects.requireNonNull(System.getenv("TEST_DB_URL"),"Run scripts/test-database.ps1; no implicit DB target");
        assertTrue(url.matches("jdbc:mysql://127\\.0\\.0\\.1:13391/ouc_verify_[0-9_]+\\?.*"),"Only isolated verification database allowed");
        user=System.getenv("TEST_DB_USERNAME"); password=System.getenv("TEST_DB_PASSWORD");
        try(var c=open(); var r=c.createStatement().executeQuery("SELECT VERSION()")) {
            assertTrue(r.next()); assertEquals("9.1.0",r.getString(1));
        }
        var original = Flyway.configure().dataSource(url,user,password).cleanDisabled(true).target("2").load();
        assertEquals(2,original.migrate().migrationsExecuted);
        try (var c = open()) {
            fixture(c);
            sql(c,"UPDATE sc SET grade=82.5");
        }
        flyway=Flyway.configure().dataSource(url,user,password).cleanDisabled(true).target("3").load();
        assertEquals(1,flyway.migrate().migrationsExecuted);
        try (var c = open()) {
            assertEquals(1,number(c,"SELECT COUNT(*) FROM sc WHERE grade=82.5"));
            assertEquals(2,number(c,"SELECT COUNT(*) FROM teacher_class"));
            assertEquals(0,number(c,"SELECT COUNT(*) FROM teacher_course"));
            assertEquals(0,number(c,"SELECT COUNT(*) FROM enrollment_request"));
            assertEquals(1,number(c,"SELECT COUNT(*) FROM enrollment_window WHERE opens_at IS NULL AND closes_at IS NULL"));
            sql(c,"DELETE FROM sc");
            sql(c,"DELETE FROM teacher_class");
            sql(c,"DELETE FROM sys_account_role");
            sql(c,"DELETE FROM student");
            sql(c,"DELETE FROM teacher");
            sql(c,"DELETE FROM academic_class");
            sql(c,"UPDATE course SET cpno=NULL WHERE cpno IS NOT NULL");
            sql(c,"DELETE FROM course");
            sql(c,"DELETE FROM sys_account");
        }
        flyway.validate();
        assertEquals(0,flyway.migrate().migrationsExecuted);
    }
    static void fixture(Connection c) throws SQLException {
        account(c,1,"STUDENT"); account(c,2,"TEACHER"); account(c,3,"NONE");
        account(c,4,"STUDENT"); account(c,5,"TEACHER");
        sql(c,"INSERT INTO academic_class VALUES (1,'虚构班级甲',2026),(2,'虚构班级乙',2026)");
        sql(c,"INSERT INTO student(sno,sname,ssex,sage,sdept,class_id,account_id) VALUES (100000001,'虚构学生甲',0,20,'演示院系',1,1),(100000002,'虚构学生乙',1,21,'演示院系',2,4)");
        sql(c,"INSERT INTO teacher(teacher_id,tname,tdept,account_id) VALUES (1,'虚构教师甲','演示院系',2),(2,'虚构教师乙','演示院系',5)");
        sql(c,"INSERT INTO course VALUES (200000001,'演示课程甲',NULL,3.0),(200000002,'演示课程乙',200000001,2.0)");
        if (number(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='teacher_course'") == 1) {
            sql(c,"INSERT INTO teacher_course VALUES (1,200000001),(2,200000002)");
        } else {
            sql(c,"INSERT INTO teacher_class VALUES (1,1),(2,2)");
        }
        sql(c,"INSERT INTO sc VALUES (100000001,200000001,NULL)");
        sql(c,"INSERT INTO sys_account_role SELECT 3,role_id FROM sys_role WHERE role_code='ADMIN'");
    }
    interface Check { void run(Connection c) throws Exception; }
    record Case(String name, Check check) {}
    static Case rejects(String name, int code, String statement) {
        return new Case(name,c->{ var e=assertThrows(SQLException.class,()->sql(c,statement)); assertEquals(code,e.getErrorCode()); });
    }
    @TestFactory Stream<DynamicTest> constraints() {
        var cases=new ArrayList<Case>();
        cases.add(new Case("twelve business tables plus historical teacher classes and Flyway",
                c->assertEquals(14,number(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()"))));
        cases.add(new Case("three fixed initialized roles",c->assertEquals(3,number(c,"SELECT COUNT(*) FROM sys_role WHERE role_code IN ('ADMIN','TEACHER','STUDENT')"))));
        cases.add(new Case("all tables InnoDB",c->assertEquals(0,number(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND engine<>'InnoDB'"))));
        cases.add(new Case("all CHECK constraints enforced",c->assertEquals(0,number(c,"SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND constraint_type='CHECK' AND enforced<>'YES'"))));
        cases.add(new Case("required secondary indexes",c->assertEquals(9,number(c,"SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema=DATABASE() AND index_name IN ('ix_student_class','ix_student_dept','ix_sc_course','ix_teacher_course_course','ix_enrollment_request_course','ix_account_role_role','ix_audit_created','ix_audit_actor','ix_course_prerequisite')"))));
        cases.add(new Case("only audit SET NULL; no cascading FKs",c->{
            assertEquals(0,number(c,"SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND (delete_rule='CASCADE' OR update_rule<>'RESTRICT')"));
            assertEquals(1,number(c,"SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND delete_rule='SET NULL'"));
        }));
        cases.add(rejects("duplicate student PK",1062,"INSERT INTO student SELECT * FROM student WHERE sno=100000001"));
        cases.add(rejects("student PK NULL",1048,"UPDATE student SET sno=NULL WHERE sno=100000001"));
        cases.add(rejects("student sno below range",3819,"UPDATE student SET sno=99999999 WHERE sno=100000002"));
        cases.add(rejects("student sno above range",3819,"UPDATE student SET sno=1000000000 WHERE sno=100000002"));
        cases.add(rejects("course PK duplicate",1062,"INSERT INTO course VALUES (200000001,'重复',NULL,2)"));
        cases.add(rejects("course PK NULL",1048,"INSERT INTO course VALUES (NULL,'空主键',NULL,2)"));
        cases.add(rejects("course cno below range",3819,"INSERT INTO course VALUES (99999999,'越界',NULL,2)"));
        cases.add(rejects("course cno above range",3819,"INSERT INTO course VALUES (1000000000,'越界',NULL,2)"));
        cases.add(rejects("duplicate sc composite PK",1062,"INSERT INTO sc VALUES (100000001,200000001,80)"));
        cases.add(rejects("sc NULL key",1048,"INSERT INTO sc VALUES (NULL,200000001,80)"));
        cases.add(rejects("sc missing student",1452,"INSERT INTO sc VALUES (999999999,200000001,80)"));
        cases.add(rejects("sc missing course",1452,"INSERT INTO sc VALUES (100000001,999999999,80)"));
        cases.add(rejects("student missing class",1452,"UPDATE student SET class_id=999 WHERE sno=100000001"));
        cases.add(rejects("student missing account",1452,"UPDATE student SET account_id=999 WHERE sno=100000001"));
        cases.add(rejects("teacher missing account",1452,"UPDATE teacher SET account_id=999 WHERE teacher_id=1"));
        cases.add(rejects("teaching missing teacher",1452,"INSERT INTO teacher_course VALUES (999,200000001)"));
        cases.add(rejects("teaching missing course",1452,"INSERT INTO teacher_course VALUES (1,999999999)"));
        cases.add(rejects("teaching duplicate composite PK",1062,"INSERT INTO teacher_course VALUES (1,200000001)"));
        cases.add(rejects("window singleton",3819,"INSERT INTO enrollment_window(window_id) VALUES (2)"));
        cases.add(rejects("window requires both bounds",3819,"UPDATE enrollment_window SET opens_at=UTC_TIMESTAMP()"));
        cases.add(rejects("window end must be after start",3819,"UPDATE enrollment_window SET opens_at=UTC_TIMESTAMP(),closes_at=UTC_TIMESTAMP()"));
        cases.add(rejects("request missing student",1452,"INSERT INTO enrollment_request(sno,cno) VALUES (999999999,200000002)"));
        cases.add(rejects("request missing course",1452,"INSERT INTO enrollment_request(sno,cno) VALUES (100000001,999999999)"));
        cases.add(rejects("request decision requires time",3819,"INSERT INTO enrollment_request(sno,cno,status) VALUES (100000001,200000002,'APPROVED')"));
        cases.add(rejects("request status enforced",3819,"INSERT INTO enrollment_request(sno,cno,status) VALUES (100000001,200000002,'OTHER')"));
        cases.add(new Case("one pending request; rejected history retained on retry",c->{
            var insert = "INSERT INTO enrollment_request(sno,cno) VALUES (100000001,200000002)";
            sql(c,insert);
            assertEquals(1062,assertThrows(SQLException.class,()->sql(c,insert)).getErrorCode());
            sql(c,"UPDATE enrollment_request SET status='REJECTED',decided_at=UTC_TIMESTAMP()");
            sql(c,insert);
            assertEquals(2,number(c,"SELECT COUNT(*) FROM enrollment_request WHERE sno=100000001 AND cno=200000002"));
        }));
        cases.add(new Case("archive imposes no current class or course authorization",c->{
            sql(c,"INSERT INTO teacher_class VALUES (1,99)");
            assertEquals(1,number(c,"SELECT COUNT(*) FROM teacher_course WHERE teacher_id=1"));
        }));
        cases.add(rejects("course missing prerequisite",1452,"UPDATE course SET cpno=999999999 WHERE cno=200000002"));
        cases.add(rejects("course self prerequisite",3819,"UPDATE course SET cpno=cno WHERE cno=200000002"));
        cases.add(rejects("grade below zero",3819,"UPDATE sc SET grade=-0.01"));
        cases.add(rejects("grade above hundred",3819,"UPDATE sc SET grade=100.01"));
        cases.add(new Case("grade NULL and inclusive endpoints",c->{sql(c,"UPDATE sc SET grade=0");sql(c,"UPDATE sc SET grade=100");sql(c,"UPDATE sc SET grade=NULL");assertEquals(1,number(c,"SELECT COUNT(*) FROM sc WHERE grade IS NULL"));}));
        cases.add(new Case("nullable prerequisite",c->assertEquals(1,number(c,"SELECT COUNT(*) FROM course WHERE cpno IS NULL"))));
        cases.add(rejects("age above 120",3819,"UPDATE student SET sage=121 WHERE sno=100000001"));
        cases.add(rejects("age negative unsigned",1264,"UPDATE student SET sage=-1 WHERE sno=100000001"));
        cases.add(new Case("age endpoints",c->{sql(c,"UPDATE student SET sage=0");sql(c,"UPDATE student SET sage=120");}));
        cases.add(rejects("invalid sex",3819,"UPDATE student SET ssex=2 WHERE sno=100000001"));
        cases.add(rejects("credit zero",3819,"UPDATE course SET ccredit=0 WHERE cno=200000002"));
        cases.add(rejects("credit negative",3819,"UPDATE course SET ccredit=-1 WHERE cno=200000002"));
        cases.add(rejects("delete referenced student",1451,"DELETE FROM student WHERE sno=100000001"));
        cases.add(rejects("delete prerequisite course",1451,"DELETE FROM course WHERE cno=200000001"));
        cases.add(new Case("delete enrolled leaf course",c->{sql(c,"INSERT INTO sc VALUES (100000001,200000002,80)");var e=assertThrows(SQLException.class,()->sql(c,"DELETE FROM course WHERE cno=200000002"));assertEquals(1451,e.getErrorCode());}));
        cases.add(rejects("delete referenced class",1451,"DELETE FROM academic_class WHERE class_id=1"));
        cases.add(rejects("delete assigned teacher",1451,"DELETE FROM teacher WHERE teacher_id=1"));
        cases.add(rejects("delete bound account",1451,"DELETE FROM sys_account WHERE account_id=1"));
        cases.add(rejects("delete assigned role",1451,"DELETE FROM sys_role WHERE role_code='ADMIN'"));
        cases.add(rejects("duplicate account role",1062,"INSERT INTO sys_account_role SELECT 3,role_id FROM sys_role WHERE role_code='ADMIN'"));
        cases.add(rejects("role missing account",1452,"INSERT INTO sys_account_role SELECT 999,role_id FROM sys_role WHERE role_code='ADMIN'"));
        cases.add(rejects("role missing role",1452,"INSERT INTO sys_account_role VALUES (3,999)"));
        cases.add(rejects("fourth role forbidden",3819,"INSERT INTO sys_role(role_code,role_name) VALUES ('OTHER','其他')"));
        cases.add(rejects("student cannot bind teacher account",1452,"UPDATE student SET account_id=2 WHERE sno=100000001"));
        cases.add(rejects("teacher cannot bind student account",1452,"INSERT INTO teacher(tname,tdept,account_id) VALUES ('虚构教师丙','演示院系',1)"));
        cases.add(rejects("forged student discriminator",3819,"UPDATE student SET profile_kind='TEACHER',account_id=2 WHERE sno=100000001"));
        cases.add(rejects("forged teacher discriminator",3819,"UPDATE teacher SET profile_kind='STUDENT',account_id=1 WHERE teacher_id=1"));
        cases.add(rejects("bound account type change blocked",1451,"UPDATE sys_account SET profile_kind='TEACHER' WHERE account_id=1"));
        cases.add(rejects("student account unique",1062,"INSERT INTO student(sno,sname,ssex,sage,sdept,class_id,account_id) VALUES (100000003,'虚构学生丙',0,20,'演示院系',1,1)"));
        cases.add(rejects("teacher account unique",1062,"INSERT INTO teacher(tname,tdept,account_id) VALUES ('虚构教师丙','演示院系',2)"));
        cases.add(rejects("class name year unique",1062,"INSERT INTO academic_class(class_name,enrollment_year) VALUES ('虚构班级甲',2026)"));
        cases.add(rejects("year out of range",3819,"UPDATE academic_class SET enrollment_year=1800 WHERE class_id=1"));
        cases.add(rejects("blank name",3819,"UPDATE student SET sname='  ' WHERE sno=100000001"));
        cases.add(rejects("uppercase username not canonical",3819,"UPDATE sys_account SET username='UPPERCASE' WHERE account_id=3"));
        cases.add(rejects("duplicate normalized username",1062,"UPDATE sys_account SET username='fixture-1' WHERE account_id=3"));
        cases.add(rejects("invalid boolean",3819,"UPDATE sys_account SET must_change_password=2 WHERE account_id=3"));
        cases.add(rejects("invalid account status",3819,"UPDATE sys_account SET status='OTHER' WHERE account_id=3"));
        cases.add(rejects("enabled TOTP requires ciphertext",3819,"UPDATE sys_account SET totp_enabled=1 WHERE account_id=3"));
        cases.add(rejects("disabled TOTP forbids stale step",3819,"UPDATE sys_account SET totp_last_used_step=1 WHERE account_id=3"));
        cases.add(rejects("non Argon2 marker rejected",3819,"UPDATE sys_account SET password_hash='invalid' WHERE account_id=3"));
        cases.add(rejects("invalid audit outcome",3819,"INSERT INTO sys_audit_log(action,outcome) VALUES ('TEST','OTHER')"));
        cases.add(rejects("audit missing actor",1452,"INSERT INTO sys_audit_log(actor_account_id,action,outcome) VALUES (999,'TEST','SUCCESS')"));
        cases.add(new Case("audit survives account delete SET NULL",c->{account(c,99,"NONE");sql(c,"INSERT INTO sys_audit_log(actor_account_id,action,outcome) VALUES (99,'TEST','SUCCESS')");sql(c,"DELETE FROM sys_account WHERE account_id=99");assertEquals(1,number(c,"SELECT COUNT(*) FROM sys_audit_log WHERE actor_account_id IS NULL"));}));
        cases.add(new Case("rollback account role profile and audit",c->{var s=c.setSavepoint();account(c,98,"STUDENT");sql(c,"INSERT INTO sys_account_role SELECT 98,role_id FROM sys_role WHERE role_code='STUDENT'");sql(c,"INSERT INTO sys_audit_log(actor_account_id,action,outcome) VALUES (98,'TEST','SUCCESS')");assertThrows(SQLException.class,()->sql(c,"INSERT INTO student(sno,sname,ssex,sage,sdept,class_id,account_id) VALUES (100000098,'虚构回滚',0,20,'演示院系',999,98)"));c.rollback(s);assertEquals(0,number(c,"SELECT COUNT(*) FROM sys_account WHERE account_id=98"));assertEquals(0,number(c,"SELECT COUNT(*) FROM sys_account_role WHERE account_id=98"));assertEquals(0,number(c,"SELECT COUNT(*) FROM sys_audit_log WHERE actor_account_id=98"));}));
        cases.add(new Case("multi role account without dual profiles",c->{sql(c,"INSERT INTO sys_account_role SELECT 1,role_id FROM sys_role WHERE role_code IN ('ADMIN','STUDENT')");assertEquals(2,number(c,"SELECT COUNT(*) FROM sys_account_role WHERE account_id=1"));}));
        cases.add(new Case("student SQL derives self from account",c->assertEquals(1,number(c,"SELECT COUNT(*) FROM student WHERE account_id=?",1))));
        cases.add(new Case("teacher SQL includes course scope",c->{String q="SELECT COUNT(*) FROM sc JOIN teacher_course tc USING(cno) JOIN teacher t USING(teacher_id) WHERE t.account_id=? AND sc.cno=?"; assertEquals(1,number(c,q,2,200000001)); assertEquals(0,number(c,q,5,200000001));}));
        cases.add(new Case("bound injection value does not broaden query",c->assertEquals(0,number(c,"SELECT COUNT(*) FROM sys_account WHERE username=?","' OR '1'='1"))));
        cases.add(new Case("TOTP step consumed only once",c->{sql(c,"UPDATE sys_account SET totp_enabled=1,totp_secret_encrypted=?,totp_last_used_step=100 WHERE account_id=3",new byte[29]);try(var p=c.prepareStatement("UPDATE sys_account SET totp_last_used_step=101 WHERE account_id=3 AND totp_last_used_step<101")){assertEquals(1,p.executeUpdate());assertEquals(0,p.executeUpdate());}}));
        cases.add(rejects("class duplicate PK",1062,"INSERT INTO academic_class VALUES (1,'不同班名',2026)"));
        cases.add(rejects("teacher duplicate PK",1062,"INSERT INTO teacher(teacher_id,tname,tdept,account_id) VALUES (1,'虚构教师','演示院系',3)"));
        cases.add(rejects("role duplicate PK",1062,"INSERT INTO sys_role(role_id,role_code,role_name) SELECT role_id,role_code,role_name FROM sys_role WHERE role_code='ADMIN'"));
        cases.add(rejects("account duplicate PK",1062,"INSERT INTO sys_account(account_id,username,password_hash) VALUES (3,'different-name','$argon2id$unusable-fixture')"));
        cases.add(new Case("audit duplicate PK",c->{sql(c,"INSERT INTO sys_audit_log(audit_id,action,outcome) VALUES (88,'TEST','SUCCESS')");assertEquals(1062,assertThrows(SQLException.class,()->sql(c,"INSERT INTO sys_audit_log(audit_id,action,outcome) VALUES (88,'TEST','SUCCESS')")).getErrorCode());}));
        cases.add(rejects("blank teacher name",3819,"UPDATE teacher SET tname=' ' WHERE teacher_id=1"));
        cases.add(rejects("blank teacher department",3819,"UPDATE teacher SET tdept=' ' WHERE teacher_id=1"));
        cases.add(rejects("blank student department",3819,"UPDATE student SET sdept=' ' WHERE sno=100000001"));
        cases.add(rejects("blank class name",3819,"UPDATE academic_class SET class_name=' ' WHERE class_id=1"));
        cases.add(rejects("blank course name",3819,"UPDATE course SET cname=' ' WHERE cno=200000002"));
        cases.add(rejects("blank role name",3819,"UPDATE sys_role SET role_name=' ' WHERE role_code='ADMIN'"));
        cases.add(rejects("blank audit action",3819,"INSERT INTO sys_audit_log(action,outcome) VALUES (' ','SUCCESS')"));
        cases.add(rejects("account kind whitelist",3819,"UPDATE sys_account SET profile_kind='OTHER' WHERE account_id=3"));
        cases.add(new Case("negative TOTP step",c->{sql(c,"UPDATE sys_account SET totp_enabled=1,totp_secret_encrypted=? WHERE account_id=3",new byte[29]);assertEquals(3819,assertThrows(SQLException.class,()->sql(c,"UPDATE sys_account SET totp_last_used_step=-1 WHERE account_id=3")).getErrorCode());}));
        cases.add(new Case("multi step cycle protocol rejects",c->{sql(c,"INSERT INTO course VALUES (200000003,'演示课程丙',200000002,2)");assertEquals("45000",assertThrows(SQLException.class,()->setPrerequisite(c,200000001,200000003)).getSQLState());}));
        return cases.stream().map(t->DynamicTest.dynamicTest(t.name(),()->{try(var c=open()){c.setAutoCommit(false);try{fixture(c);t.check().run(c);}finally{c.rollback();}}}));
    }
    @Test void concurrentProfileBinding() throws Exception {
        try(var c=open()){account(c,100,"NONE");sql(c,"INSERT INTO academic_class VALUES (100,'虚构并发班级',2026)");}
        var executor=Executors.newSingleThreadExecutor();
        try(var a=open()) {
            a.setAutoCommit(false);
            sql(a,"UPDATE sys_account SET profile_kind='STUDENT' WHERE account_id=100");
            var started=new CountDownLatch(1);
            var b=executor.submit(()->{try(var c=open()){c.setAutoCommit(false);started.countDown();try{sql(c,"UPDATE sys_account SET profile_kind='TEACHER' WHERE account_id=100");sql(c,"INSERT INTO teacher(tname,tdept,account_id) VALUES ('虚构并发教师','演示院系',100)");c.commit();return 0;}catch(SQLException e){c.rollback();return e.getErrorCode();}}});
            assertTrue(started.await(3,TimeUnit.SECONDS));
            sql(a,"INSERT INTO student(sno,sname,ssex,sage,sdept,class_id,account_id) VALUES (100000100,'虚构并发学生',0,20,'演示院系',100,100)");
            a.commit();assertEquals(1451,b.get(10,TimeUnit.SECONDS));
            assertEquals(0,number(a,"SELECT COUNT(*) FROM teacher WHERE account_id=100"));
        } finally { executor.shutdownNow(); }
    }
    // Reference protocol to carry into Course Service in phase 3.
    static void setPrerequisite(Connection c,long course,long prerequisite) throws SQLException {
        number(c,"SELECT role_id FROM sys_role WHERE role_code='ADMIN' FOR UPDATE");
        var visited=new HashSet<Long>();long current=prerequisite;
        while(current!=0){
            if(current==course || !visited.add(current)) throw new SQLException("prerequisite cycle","45000");
            try(var p=c.prepareStatement("SELECT cpno FROM course WHERE cno=? FOR UPDATE")){p.setLong(1,current);try(var r=p.executeQuery()){if(!r.next())throw new SQLException("missing course","45000");current=r.getLong(1);}}
        }
        sql(c,"UPDATE course SET cpno=? WHERE cno=?",prerequisite,course);
    }
    @Test void concurrentPrerequisiteCycleProtocol() throws Exception {
        try(var c=open()){sql(c,"INSERT INTO course VALUES (300000001,'虚构并发课程甲',NULL,2),(300000002,'虚构并发课程乙',NULL,2)");}
        var executor=Executors.newSingleThreadExecutor();
        try(var a=open()) {
            a.setAutoCommit(false);setPrerequisite(a,300000001,300000002);
            var started=new CountDownLatch(1);
            var b=executor.submit(()->{try(var c=open()){c.setAutoCommit(false);started.countDown();try{setPrerequisite(c,300000002,300000001);c.commit();return "accepted";}catch(SQLException e){c.rollback();return e.getSQLState();}}});
            assertTrue(started.await(3,TimeUnit.SECONDS));a.commit();assertEquals("45000",b.get(10,TimeUnit.SECONDS));
            assertEquals(0,number(a,"SELECT COUNT(*) FROM course WHERE cno=300000002 AND cpno IS NOT NULL"));
        } finally { executor.shutdownNow(); }
    }
    @Test void documentedProvisioningMigrationAndLeastPrivilege() throws Exception {
        var passwords=new HashMap<String,String>();
        try(var c=open();var statement=c.createStatement()) {
            String source=Files.readString(Path.of("../database/provision.sql")).replaceAll("(?m)--.*$","");
            for(String command:source.split(";")) {
                if(command.isBlank())continue;
                boolean result=statement.execute(command);
                if(result && command.contains("CREATE USER")) {
                    try(var r=statement.getResultSet()) {
                        assertTrue(r.next());passwords.put(r.getString(1),r.getString(3));
                    }
                }
            }
        }
        assertEquals(2,passwords.size());
        String provisionedUrl=url.replaceFirst("/ouc_verify_[0-9_]+\\?","/ouc_academic?");
        var builder=Flyway.configure().dataSource(provisionedUrl,"ouc_migrator",passwords.get("ouc_migrator")).cleanDisabled(true);
        assertEquals(3,builder.target("3").load().migrate().migrationsExecuted);
        try (var historical=DriverManager.getConnection(provisionedUrl,user,password)) {
            fixture(historical);
            sql(historical,"UPDATE student SET class_id=1,sdept='生物学院' WHERE sno=100000002");
            sql(historical,"UPDATE sc SET grade=82.5");
            sql(historical,"INSERT INTO enrollment_request(sno,cno) VALUES (100000001,200000002)");
        }
        var migration=builder.target("latest").load();
        assertEquals(3,migration.migrate().migrationsExecuted);
        migration.validate();
        assertEquals(0,migration.migrate().migrationsExecuted);
        try(var c=open();var statement=c.createStatement()) {
            statement.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.teacher_class TO 'ouc_app'@'localhost'");
            statement.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ouc_academic.sc TO 'ouc_app'@'localhost'");
            for(String command:Files.readString(Path.of("../database/runtime-grants.sql")).replaceAll("(?m)--.*$","").split(";")) {
                if(!command.isBlank())statement.execute(command);
            }
        }
        try(var c=DriverManager.getConnection(provisionedUrl,"ouc_app",passwords.get("ouc_app"))) {
            c.setAutoCommit(false);
            try {
                assertTrue(number(c,"SELECT role_id FROM sys_role WHERE role_code='ADMIN' FOR UPDATE")>0);
                assertEquals(1,number(c,"SELECT COUNT(*) FROM academic_term WHERE archived=1 AND starts_on IS NULL AND opens_at IS NULL"));
                assertEquals(1,number(c,"SELECT COUNT(*) FROM section_enrollment WHERE grade=82.5"));
                assertEquals(2,number(c,"SELECT COUNT(*) FROM offering_teacher"));
                assertEquals(2,number(c,"SELECT COUNT(*) FROM course_department"));
                assertEquals(1062,assertThrows(SQLException.class,()->sql(c,
                    "INSERT INTO course_department SELECT cno,department_id FROM course_department LIMIT 1")).getErrorCode());
                assertEquals(1,number(c,"SELECT COUNT(*) FROM section_request WHERE status='PENDING'"));
                assertEquals(2,number(c,"SELECT COUNT(DISTINCT s.class_id) FROM student s"));
                assertEquals(1,number(c,"SELECT COUNT(*) FROM student s JOIN academic_class a USING(class_id) JOIN department d USING(department_id) WHERE s.sno=100000002 AND d.name='生物学院'"));
                sql(c,"INSERT INTO sys_audit_log(action,outcome) VALUES ('TEST','SUCCESS')");
                assertEquals(1062,assertThrows(SQLException.class,()->sql(c,
                    "INSERT INTO section_request(sno,offering_id) SELECT sno,offering_id FROM section_request")).getErrorCode());
                assertEquals(3819,assertThrows(SQLException.class,()->sql(c,
                    "UPDATE section_request SET status='WITHDRAWN'")).getErrorCode());
                sql(c,"UPDATE section_request SET status='WITHDRAWN',decided_at=UTC_TIMESTAMP()");
                sql(c,"INSERT INTO section_request(sno,offering_id) SELECT sno,offering_id FROM section_request");
                assertEquals(2,number(c,"SELECT COUNT(*) FROM section_request"));
                assertEquals(3819,assertThrows(SQLException.class,()->sql(c,
                    "INSERT INTO teaching_slot SELECT offering_id,1,720,700,'合成地点' FROM course_offering LIMIT 1")).getErrorCode());
                assertEquals(1452,assertThrows(SQLException.class,()->sql(c,
                    "INSERT INTO teaching_slot VALUES (9999,1,700,720,'合成地点')")).getErrorCode());
                assertEquals(3819,assertThrows(SQLException.class,()->sql(c,
                    "INSERT INTO profile_request(account_id,previous_name,proposed_name,photo_action) VALUES (1,'甲','乙','KEEP')")).getErrorCode());
                assertEquals(3819,assertThrows(SQLException.class,()->sql(c,
                    "INSERT INTO award_round(term_id,category,title,description,opens_at,closes_at) SELECT term_id,'AID','演示','演示',UTC_TIMESTAMP(),UTC_TIMESTAMP() FROM academic_term LIMIT 1")).getErrorCode());
                for(String command:List.of("CREATE TABLE forbidden(id INT)","UPDATE sys_role SET role_name='changed'","INSERT INTO sys_role(role_code,role_name) VALUES ('OTHER','other')","UPDATE sys_audit_log SET outcome='FAILURE'","DELETE FROM sys_audit_log","DELETE FROM sys_account","SELECT * FROM flyway_schema_history",
                        "SELECT * FROM teacher_class","SELECT * FROM sc","DELETE FROM section_request","UPDATE section_request SET offering_id=99")) {
                    var e=assertThrows(SQLException.class,()->{try(var s=c.createStatement()){s.execute(command);}});
                    assertEquals(command.startsWith("UPDATE sys_role") || command.startsWith("UPDATE section_request") ? 1143 : 1142,
                            e.getErrorCode(),command);
                }
            } finally {c.rollback();}
        }
        passwords.clear();
    }
    static void disableAdmin(Connection c,long account) throws SQLException {
        number(c,"SELECT role_id FROM sys_role WHERE role_code='ADMIN' FOR UPDATE");
        int active=0;
        try(var p=c.prepareStatement("SELECT a.account_id FROM sys_account a JOIN sys_account_role ar ON ar.account_id=a.account_id JOIN sys_role r ON r.role_id=ar.role_id WHERE r.role_code='ADMIN' AND a.status='ACTIVE' FOR UPDATE");var rows=p.executeQuery()) {
            while(rows.next())active++;
        }
        if(active<=1)throw new SQLException("last active administrator","45000");
        sql(c,"UPDATE sys_account SET status='DISABLED',auth_version=auth_version+1 WHERE account_id=?",account);
    }
    @Test void concurrentLastAdministratorProtocol() throws Exception {
        try(var c=open()){account(c,800,"NONE");account(c,801,"NONE");sql(c,"INSERT INTO sys_account_role SELECT 800,role_id FROM sys_role WHERE role_code='ADMIN'");sql(c,"INSERT INTO sys_account_role SELECT 801,role_id FROM sys_role WHERE role_code='ADMIN'");}
        var executor=Executors.newSingleThreadExecutor();
        try(var a=open()) {
            a.setAutoCommit(false);disableAdmin(a,800);
            var started=new CountDownLatch(1);
            var b=executor.submit(()->{try(var c=open()){c.setAutoCommit(false);started.countDown();try{disableAdmin(c,801);c.commit();return "accepted";}catch(SQLException e){c.rollback();return e.getSQLState();}}});
            assertTrue(started.await(3,TimeUnit.SECONDS));a.commit();assertEquals("45000",b.get(10,TimeUnit.SECONDS));
            assertEquals(1,number(a,"SELECT COUNT(*) FROM sys_account WHERE account_id IN (800,801) AND status='ACTIVE'"));
        } finally {executor.shutdownNow();}
    }
}
