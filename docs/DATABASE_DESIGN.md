# 数据库设计

基线：MySQL 9.1.0，数据库ouc_academic，InnoDB，utf8mb4_0900_ai_ci；连接和DATETIME(6)统一UTC。SQL唯一权威来源：[V1](../backend/src/main/resources/db/migration/V1__create_core_tables.sql)和[V2](../backend/src/main/resources/db/migration/V2__seed_roles.sql)。本文不是另一个建表脚本。共十张业务表，Flyway另建flyway_schema_history，验收时物理表数为11。

## 概念模型与ER图

学生属于一个班级，班级可为空班；教师与班级多对多，学生与课程多对多。账号可不绑定业务档案，若绑定只能为学生或教师之一；纯管理员无需档案。账号角色多对多，档案类型不等于当前角色。课程可有0或1个直接先修，被0到多门课程引用。审计操作人可为空。

```mermaid
erDiagram
    academic_class ||--o{ student : contains
    teacher ||--o{ teacher_class : assigned
    academic_class ||--o{ teacher_class : managed_by
    student ||--o{ sc : enrolls
    course ||--o{ sc : selected
    course o|--o{ course : prerequisite
    sys_account ||--o| student : binds_exclusively
    sys_account ||--o| teacher : binds_exclusively
    sys_account ||--o{ sys_account_role : owns
    sys_role ||--o{ sys_account_role : grants
    sys_account o|--o{ sys_audit_log : acts
```

包含字段的完整图源见 [er.mmd](er.mmd)。图的两条账号绑定边必须结合互斥约束阅读，单独画两条1:0..1边不能表达XOR。D01用类型判别列、CHECK和复合FK实现数据库级互斥，Service还负责角色一致性。

## 字段字典

以下未注明NULL的字段均NOT NULL；所有PK隐含NOT NULL，内部自增ID为BIGINT UNSIGNED（role_id为SMALLINT UNSIGNED）。AUTO_INCREMENT列插入NULL会分配新ID，不应把它误写为“NULL插入必失败”。非自增的sno/cno与复合PK显式NULL必须失败。所有业务主键普通接口不可改。自增ID在API以字符串传递，Java使用有符号long上限内的值。

### sys_account

| 字段 | 类型/默认 | 约束与用途 |
|---|---|---|
| account_id | BIGINT UNSIGNED，自增 | PK |
| username | VARCHAR(64)，ascii_general_ci | UNIQUE；规范小写ASCII 3–64位；首字母数字，后续字母数字._-；服务端先trim/转小写，CHECK拒绝非规范值 |
| password_hash | VARCHAR(255)，ascii_bin | Argon2id编码；CHECK仅检查前缀，不验证哈希算法正确性 |
| status | VARCHAR(8)，ascii_bin，ACTIVE | CHECK ACTIVE/DISABLED |
| profile_kind | VARCHAR(7)，ascii_bin，NONE | CHECK NONE/STUDENT/TEACHER；UNIQUE(account_id,profile_kind)供复合FK引用 |
| must_change_password | BOOLEAN，true | CHECK 0/1；临时密码强制改密 |
| totp_secret_encrypted | VARBINARY(256)，NULL | 带版本AES-GCM封装；启用时非NULL且长度至少29，关闭时NULL |
| totp_enabled | BOOLEAN，false | CHECK 0/1及与密文一致性 |
| totp_last_used_step | BIGINT，NULL | 非负；关闭时NULL；成功消费步数，用于防重放 |
| auth_version | BIGINT UNSIGNED，0 | 密码/权限/状态等改变递增，Session逐请求核对 |
| failed_login_count | SMALLINT UNSIGNED，0 | 原子失败计数；真实限流阈值由Service执行 |
| locked_until | DATETIME(6)，NULL | 临时锁定到期UTC |
| last_login_at | DATETIME(6)，NULL | 最近完整认证成功UTC |
| created_at | DATETIME(6)，CURRENT_TIMESTAMP(6) | 创建UTC |
| updated_at | DATETIME(6)，CURRENT_TIMESTAMP(6) | ON UPDATE CURRENT_TIMESTAMP(6)，更新UTC |

### sys_role / sys_account_role

| 表.字段 | 类型 | 约束与用途 |
|---|---|---|
| sys_role.role_id | SMALLINT UNSIGNED，自增 | PK，不依赖具体数值ID |
| sys_role.role_code | VARCHAR(20)，ascii_bin | UNIQUE，CHECK ADMIN/TEACHER/STUDENT；V2插入3行 |
| sys_role.role_name | VARCHAR(50) | trim后非空，中文名称 |
| sys_role.description | VARCHAR(255)，NULL | 说明 |
| sys_account_role.account_id | BIGINT UNSIGNED | 复合PK第一列，FK账号 |
| sys_account_role.role_id | SMALLINT UNSIGNED | 复合PK第二列，FK角色 |

固定ADMIN角色行是课程写入与首次管理员引导的锁锚。MySQL9.1实测要求FOR UPDATE除SELECT外还具有写/锁权限，运行账号只补UPDATE(description)列级授权，不允许改role_id/code/name或增删角色；没有描述编辑API。普通账号可暂时无角色，有STUDENT/TEACHER角色必须有实际同类档案，此存在性由Service同事务保证，不声称FK自动保证角色语义。

### academic_class

| 字段 | 类型 | 约束与用途 |
|---|---|---|
| class_id | BIGINT UNSIGNED，自增 | PK |
| class_name | VARCHAR(80) | trim后非空，与enrollment_year联合UNIQUE |
| enrollment_year | SMALLINT UNSIGNED | CHECK 1900–2100；固定可解释范围，不用非确定CURRENT_DATE写CHECK |

### student

| 字段 | 类型 | 约束与用途 |
|---|---|---|
| sno | BIGINT UNSIGNED | PK，CHECK 100000000–999999999 |
| sname | VARCHAR(50) | trim后非空，合成演示姓名 |
| ssex | TINYINT UNSIGNED | CHECK 0男/1女，项目约定非课程标准 |
| sage | TINYINT UNSIGNED | CHECK 0–120，录入年龄快照，不自动增长 |
| sdept | VARCHAR(50) | trim后非空，院系未单独建表 |
| class_id | BIGINT UNSIGNED | FK班级，不可NULL |
| account_id | BIGINT UNSIGNED | UNIQUE，每个学生一个账号 |
| profile_kind | VARCHAR(7)，ascii_bin，默认STUDENT | CHECK恒为STUDENT，与account_id复合FK指向账号同名UNIQUE键 |

### teacher / teacher_class

| 表.字段 | 类型 | 约束与用途 |
|---|---|---|
| teacher.teacher_id | BIGINT UNSIGNED，自增 | PK |
| teacher.tname | VARCHAR(50) | trim后非空 |
| teacher.tdept | VARCHAR(50) | trim后非空 |
| teacher.account_id | BIGINT UNSIGNED | UNIQUE |
| teacher.profile_kind | VARCHAR(7)，ascii_bin，默认TEACHER | CHECK恒为TEACHER，与account_id复合FK指向账号 |
| teacher_class.teacher_id | BIGINT UNSIGNED | 复合PK第一列、FK教师 |
| teacher_class.class_id | BIGINT UNSIGNED | 复合PK第二列、FK班级 |

### course / sc

| 表.字段 | 类型 | 约束与用途 |
|---|---|---|
| course.cno | BIGINT UNSIGNED | PK，CHECK九位 |
| course.cname | VARCHAR(100) | trim后非空 |
| course.cpno | BIGINT UNSIGNED，NULL | 自关联FK；CHECK cpno IS NULL OR cpno<>cno |
| course.ccredit | DECIMAL(3,1) | CHECK >0，物理上限99.9 |
| sc.sno | BIGINT UNSIGNED | 复合PK第一列、FK学生 |
| sc.cno | BIGINT UNSIGNED | 复合PK第二列、FK课程 |
| sc.grade | DECIMAL(5,2)，NULL | CHECK NULL或0–100，空与0不同 |

DECIMAL可能舍入超精度输入，数据库CHECK不负责阻止所有舍入。API用BigDecimal校验scale后才写入，不能只靠MySQL。cpno自环CHECK不检测多步环；D02串行锁+当前读遍历用于Service，并由双连接协议测试验证。禁止声称任意直接SQL也无法造多步环。

### sys_audit_log

| 字段 | 类型 | 约束与用途 |
|---|---|---|
| audit_id | BIGINT UNSIGNED，自增 | PK |
| actor_account_id | BIGINT UNSIGNED，NULL | FK账号，删除SET NULL保留日志 |
| action | VARCHAR(80)，ascii_bin | trim非空，服务端枚举白名单 |
| target_type | VARCHAR(50)，ascii_bin，NULL | 目标领域 |
| target_id | VARCHAR(100)，NULL | 内部ID，不写个人姓名 |
| outcome | VARCHAR(7)，ascii_bin | CHECK SUCCESS/FAILURE |
| detail_json | JSON，NULL | 不敏感字段白名单摘要，MySQL保证JSON语法而非隐私 |
| client_ip | VARCHAR(45)，ascii_bin，NULL | 默认不落库；未来启用限30日保留 |
| created_at | DATETIME(6)，CURRENT_TIMESTAMP(6) | UTC |

业务文字非空CHECK目前去除普通空格；服务端还必须按Unicode空白规则处理和限制长度。角色、状态、类型、操作编码用ascii_bin区分大小写。业务中文使用ai_ci，不把自选排序规则说成学校标准。

## 外键和删除

全部ON UPDATE RESTRICT。student→class、student/teacher复合→account、sc→student/course、teacher_class→teacher/class、course→course、account_role→account/role均ON DELETE RESTRICT。仅audit.actor→account为SET NULL；无CASCADE。产品不提供账号物理删除，仅停用；SET NULL为维护兼容而非UI删除入口。被引用的学生/课程/班级/教师返回409 RESOURCE_REFERENCED及关联类型，管理员显式处理关系后才可重试。删除选课会同时删除该记录成绩，确认框明确说明，不用级联实现。

## 索引与成本

| 索引 | 服务查询 | 成本/避免重复 |
|---|---|---|
| 全部PK/UNIQUE | 定位、候选键、实体完整性 | 每次写入维护B树；不重复给主键建普通索引 |
| uq_account_profile | 复合FK父键 | account_id本已唯一，但需包含判别列供FK，这是有目的的额外索引 |
| student/teacher UNIQUE(account_id)与ix_*_profile(account_id,profile_kind) | 账号一对一及复合FK子键 | 前者保证同类型一人一账号，后者让数据库检查判别FK；不是误称完全重复索引 |
| ix_student_class / ix_student_dept | 按班级、院系筛选 | 院系低基数效果依数据分布，尚无真实规模EXPLAIN证据 |
| ix_teacher_class_class | 从班级查教师 | teacher_id已由联合PK左前缀覆盖，无需另建 |
| ix_sc_course | 课程选课统计与外键 | sno已由联合PK覆盖 |
| ix_course_prerequisite | 找后续课、FK删除保护 | 课程写入维护成本 |
| ix_account_role_role | 按角色找账号，管理员计数 | account_id由联合PK覆盖 |
| ix_audit_created / ix_audit_actor | 时间分页/按操作人筛选 | 日志插入多维护两个索引，未为任意JSON字段建索引 |

LIKE '%词%'一般不受普通B树有效加速；一期小数据分页，不声称索引优化了全文包含搜索。不引入全文搜索服务。将来先收集慢查询/EXPLAIN再增加复合索引。

## 事务、隔离和并发

Service @Transactional；默认MySQL REPEATABLE READ，授权/防环等需要最新状态的地方用显式锁定当前读，避免一致性快照读到旧关系。统一锁顺序：需要系统锚时先ADMIN角色行，然后账号ID升序，最后具体业务记录。禁止等待用户输入时持有事务。死锁/锁超时返回可重试409，不在非幂等操作上无界自动重放。

| 操作 | 同事务写入/检查 |
|---|---|
| 新学生/教师 | 账号、类型、档案、角色、成功审计，任一步失败回滚全部 |
| 首管理员 | 锁ADMIN角色，查无任何ADMIN、插账号、角色、审计 |
| 角色/启停变化 | 先ADMIN锚，再按ID锁账号、当前读校验最后ACTIVE管理员、更新auth_version和审计，防并发归零 |
| 绑定/密码/TOTP变化 | 需要系统锚时先锁锚，再锁账号、校验绑定、更新auth_version与审计；解绑须转绑替代账号或明确删除无引用档案，不能违反account_id NOT NULL |
| 选课/成绩 | 校验对象、写sc、写审计；grade条件更新防止覆盖旧值 |
| 教师班级分配 | 锁教师账号、校验所有班级、差量增删关系、审计 |
| 课程图变化 | 锁ADMIN锚、当前读遍历、写课程、审计 |
| 失败审计 | 原事务回滚以后独立短事务；不能期待回滚事务保留日志 |

数据库不校验角色与档案的完整业务一致性、不校验MFA算法、不保证任意SQL多步防环；这是明确的Service边界。TOTP步数与状态CHECK只是防误写，auth_version只是会话失效实现基础。

## 典型SQL与课程概念映射

以下 `?` 必须用JdbcTemplate绑定，不是字符串替换示例。Repository只投影页面需要的字段。

```sql
-- 选择+投影：学生本人，身份来自Session
SELECT sno,sname,ssex,sage,sdept,class_id FROM student WHERE account_id=?;
-- 连接：教师指定班级中的某学生课程成绩，同时验证班和学生归属
SELECT s.sno,c.cno,c.cname,c.ccredit,sc.grade
FROM teacher t JOIN teacher_class tc ON tc.teacher_id=t.teacher_id
JOIN student s ON s.class_id=tc.class_id
JOIN sc ON sc.sno=s.sno JOIN course c ON c.cno=sc.cno
WHERE t.account_id=? AND tc.class_id=? AND s.sno=?
ORDER BY c.cno LIMIT ? OFFSET ?;
-- 分组统计：未录入不是0，COUNT(grade)给已评分人数
SELECT c.cno,c.cname,COUNT(sc.sno) AS enrolled,COUNT(sc.grade) AS graded,AVG(sc.grade) AS average_grade
FROM course c LEFT JOIN sc ON sc.cno=c.cno GROUP BY c.cno,c.cname;
-- 并：两个院系的学生学号（UNION去重）
SELECT sno FROM student WHERE sdept=? UNION SELECT sno FROM student WHERE sdept=?;
-- 差：尚未选任何课的学生
SELECT s.sno FROM student s WHERE NOT EXISTS (SELECT 1 FROM sc WHERE sc.sno=s.sno);
-- 交：同时选两门指定课程
SELECT a.sno FROM sc a WHERE a.cno=? AND EXISTS (SELECT 1 FROM sc b WHERE b.sno=a.sno AND b.cno=?);
-- 除的双重NOT EXISTS：选了全部课程的学生；空课程集时真空真，返回所有学生
SELECT s.sno FROM student s WHERE NOT EXISTS
 (SELECT 1 FROM course c WHERE NOT EXISTS (SELECT 1 FROM sc WHERE sc.sno=s.sno AND sc.cno=c.cno));
-- 有目的的笛卡尔积：生成候选学生-课程对，管理端小范围演示，不暴露为无界API
SELECT s.sno,c.cno FROM student s CROSS JOIN course c WHERE s.class_id=? AND c.cno=?;
```

域对应VARCHAR/整数/DECIMAL及CHECK；元组是一行；student关系的度是8（含新判别列），sc的度是3；关系模式是字段与约束定义，实例是某时刻数据。主码student.sno，候选码还包括student.account_id；sc的所有属性并不构成最小候选码，因为(sno,cno)已经唯一。复合码的两列均为主属性，grade是非主属性。FK是跨表引用（可空的cpno无需指向元组，非空则必须存在）。PK/NOT NULL体现实体完整性，FK体现参照完整性，范围CHECK体现用户定义完整性。SQL默认可能有重复行，投影要模拟集合语义时需DISTINCT。

概念层为本章ER；逻辑层为十表关系模式；外模式为角色DTO/API的数据范围，不必额外创建SQL VIEW；内模式由InnoDB索引与存储承担。隔离的测试实例只验证DDL/DML与协议，不代表生产恢复能力。

## 迁移和恢复边界

V1建十表、约束、索引；V2只初始化固定角色，绝无账号密码或个人演示记录。业务演示数据与迁移分离，本轮仅测试事务里生成虚构fixture，不提供可登录默认账号。Flyway clean禁用，baselineOnMigrate不启用；现有非空库不得直接baseline跳过检查。MySQL DDL会隐式提交，V1途中失败可能留下部分表，不能声称整份DDL自动回滚；先保存错误/检查历史与实际结构，对已有数据编写前向修复迁移，经审查后处理，禁止自动DROP或repair掩盖失败。测试脚本每次创建新的独立实例与schema，失败目录保留在.local供排查。
