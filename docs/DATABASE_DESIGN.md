# 数据库设计

## V6 当前关系模式

运行库使用 MySQL 9.1.0、InnoDB 与 utf8mb4_0900_ai_ci。应用连接使用 UTC，网页按北京时间显示，课表的每周时段直接使用北京时间。当前有 20 张业务表。另有 5 张历史快照与 Flyway 历史表。建表和迁移以 [V1–V6 SQL](../backend/src/main/resources/db/migration) 为准。

### ER 图

```mermaid
erDiagram
    department ||--o{ academic_class : contains
    department ||--o{ teacher : employs
    department ||--o{ course_department : owns
    course ||--o{ course_department : listed_under
    academic_class ||--o{ student : contains
    academic_term ||--o{ course_offering : opens
    course ||--o{ course_offering : offered_as
    course o|--o{ course : prerequisite
    course_offering ||--o{ teaching_slot : meets
    course_offering ||--o{ offering_teacher : assigned
    teacher ||--o{ offering_teacher : teaches
    course_offering ||--o{ section_enrollment : enrolls
    student ||--o{ section_enrollment : studies
    course_offering ||--o{ section_request : requested
    student ||--o{ section_request : submits
    academic_term ||--o{ award_round : schedules
    award_round ||--o{ award_application : receives
    student ||--o{ award_application : applies
    sys_account ||--o{ profile_request : submits
    student o|--o{ profile_request : student_subject
    teacher o|--o{ profile_request : teacher_subject
    sys_account ||--o| student : binds_exclusively
    sys_account ||--o| teacher : binds_exclusively
    sys_account ||--o{ sys_account_role : holds
    sys_role ||--o{ sys_account_role : grants
    sys_account o|--o{ sys_audit_log : acts
```

[带字段、键和可空性的完整 ER 源文件](er.mmd)。

### 关系与键

| 关系 | 字段、约束与业务含义 |
|---|---|
| department | `department_id` 自增 PK，`name` 非空文字且唯一。名称归一后只存一份。 |
| academic_class | 新增 `department_id` FK，`(department_id,class_name,enrollment_year)` 候选键。各学院可以使用相同班名。 |
| student | 通过 `class_id` 得到学院，移除冗余的 `sdept` 物理列。`hometown`、`honors`、`photo` 可空。 |
| teacher | `department_id` FK 代替 `tdept` 文字列，新增可空 `hometown`、`honors`、`photo`。 |
| course | `cno` 标识目录课程，`cpno` 可空自关联，`ccredit` 是新开班的默认学分。 |
| course_department | `(cno,department_id)` 复合 PK，分别引用课程和学院。一门课可归属多个学院，建立和更新关系与课程数据在同一事务。 |
| academic_term | `term_id` 自增 PK、`name` 唯一。`starts_on` 和 `ends_on` 定义日期区间。`opens_at`、`closes_at` 同为空时关闭选课。`archived` 为真时日期和时段均为空。 |
| course_offering | `offering_id` 自增 PK。`term_id`、`cno` 为 FK，`(term_id,cno,section)` 唯一。`credits` 为开课学分快照。 |
| offering_teacher | `(offering_id,teacher_id)` 复合 PK，双方均为 FK，支持共同授课。 |
| teaching_slot | `(offering_id,weekday,start_minute)` 为 PK，`end_minute` 采用右开边界，`location` 记录地点。每学期内周周期重复。同一时段教师或规范化比较后相同的地点只可使用一次。 |
| section_enrollment | `(sno,offering_id)` 复合 PK、两列均为 FK，`grade` 可空，非空值在 0–100。 |
| section_request | `request_id` 自增 PK，`sno` 和 `offering_id` 为 FK。含 `status`、`requested_at`、`decided_at`。生成列 `pending_slot` 在待审时为 1，其余为 NULL，唯一键 `(sno,offering_id,pending_slot)` 允许重复申请的历史。 |
| profile_request | `request_id` PK，`account_id` FK，`sno` 和 `teacher_id` 二选一。保存 `previous_name`、`proposed_name`、`hometown`、`honors`、`photo_action` 和待审 `photo`，以及 `status`、`review_note`、`submitted_at`、`reviewed_at`。学生还记录 `previous_sex`、`previous_age`、`proposed_sex`、`proposed_age`。生成列 `pending_slot` 保证每账号最多一份待审。 |
| campus_notice | `notice_id` PK。`category` 支持教务通知、选课、校运会、公示及评奖，`title` 与 `body` 非空，`published_at` 为创建时间，`visible` 决定是否展示。 |
| award_round | `round_id` PK、`term_id` FK，`(term_id,title)` 唯一。`category`、`description` 定义项目，`opens_at` 和 `closes_at` 定义申报窗口，`closed` 可立即关闭。 |
| award_application | `application_id` PK，`(round_id,sno)` 唯一且各自是 FK。申请保留 `hometown_snapshot`、`honors_snapshot`、`statement`、`status`、`review_note`、`submitted_at`、`reviewed_at`。 |
| sys_account / sys_role / sys_account_role / sys_audit_log | V1 结构沿用。档案互斥的类型复合外键、账号状态、三角色范围和审计限制继续生效。 |

### 约束、并发和查询

- 数据库使用 PK、FK、UNIQUE 和 CHECK 保证单行值域、参照完整性及同一学生同一教学班的待审唯一。学号、课程号、分数、教室文本长度和照片动作保持明确的值域。
- 学期日期不得重叠。教室与教师冲突、同学期重复选修同一目录课程、先修资格、跨表依赖和课表冲突属于多行约束。各写入口先锁固定 ADMIN 角色行，再复核账号及校验规则。这个实现牺牲部分并行写入吞吐，降低课程项目中写入交错导致的数据不一致。
- SQL 判定重叠的关系条件是同学期、同星期，旧开始 < 新结束且新开始 < 旧结束。两个相邻时段兼容。学生待审和正式选课都是占用记录。撤回只允许本人且仅限待审。审核时先转换申请状态，再核对其余占用与先修要求，审批和插入正式记录处于同一事务。失败时申请回到待审状态。
- 先修沿用「已有正式选课」规则，成绩可空。先修记录来自历史归档、同学期或更早的学期。成绩和学分是历史选课事实，学分以后修改目录也保持原记录。加权平均为 `SUM(grade*credits)/SUM(credits)`，只纳入非 NULL 成绩，零分计入；没有已录入成绩返回 NULL。
- 排名查询使用 CTE 按学生分组求所选学期的加权分，再使用 `RANK() OVER (ORDER BY weightedAverage DESC)`。采用同一套两位小数口径，同分同名次，跳过其后的相应名次。班级范围来自学籍，同班但无成绩的学生不参评，返回值仅包含本人统计和参评人数。
- `section_request(offering_id,status)` 支持任课教师待审查询。`section_enrollment`、授课映射的 FK 索引支持按班查询，课时按 `(offering_id,weekday,start_minute)` 顺序读取。教室索引支持地点匹配。申请、通告、评奖列表在服务器分页。多对多通过关系表存储，跨角色范围的连接在服务器完成。
- 个人资料审批同时写档案和审批状态，替换照片经解码后缩放再编码为 JPEG。待审副本在终态时清除。奖学金、助学金申报读取审核通过的资料并保留必要字段快照。详情只给本人或有该操作权限的管理者。
- 直接 SQL 可绕过跨表的应用校验。生产运行账号不用于人工改数据，应用权限脚本限制历史表、审计表和只允许按状态更新的字段。

### V3 升级与副本

V4 通过旧学院名解析教师与班级的学院。同一旧班混合了不同学院时，按原有学院拆班保留学生归属。空班会进入「待归属学院」，管理者可从班级管理改派。V3 的正式选课、成绩、授课关系和所有选课申请生成「历史学期（原系统）」中的教学班，保留身份、分数及申请状态。原数据没有学期或地点，历史学期保留空日期和空课表。旧全局选课窗口留档，正式学期由管理者重新开放。

V6 根据已有教学班的教师学院建立历史课程的初始归属。缺乏授课证据的课程归到「待归属学院」，管理者可在课程目录重新分配。授课教师的学院与课程所属学院独立，支持跨院授课。

升级前停止应用并备份完整数据库。Flyway 的 MySQL DDL 可能逐句提交，失败时先保留迁移日志与快照，在副本确认状态后恢复；应用包和数据库应从同一版本恢复。旧表仅供数据库管理员对照，应用账号从这些表撤权且不会继续写入。

## V1–V3 历史设计

以下记录用于解释课程概念及原迁移，V4–V6 的当前关系见上方。

基线为 MySQL 9.1.0、InnoDB、utf8mb4_0900_ai_ci，连接和时间字段统一 UTC。SQL 权威来源为 [V1](../backend/src/main/resources/db/migration/V1__create_core_tables.sql)、[V2](../backend/src/main/resources/db/migration/V2__seed_roles.sql) 和 [V3](../backend/src/main/resources/db/migration/V3__course_enrollment_workflow.sql)。V3 有 12 张业务表，另有历史 `teacher_class` 和 Flyway 历史表，共 14 张物理表。

## 概念模型与ER图

学生属于一个班级。教师与课程多对多，正式选课将学生与课程连成多对多。每条选课申请关联一名学生与一门课程，选课时段为独立的全局单行配置。账号可不绑定业务档案，绑定时只能为学生或教师之一。账号与角色多对多。课程可有 0 或 1 门直接先修课。审计操作人可为空。

```mermaid
erDiagram
    academic_class ||--o{ student : contains
    teacher ||--o{ teacher_course : assigned
    course ||--o{ teacher_course : taught_by
    student ||--o{ sc : enrolls
    course ||--o{ sc : selected
    student ||--o{ enrollment_request : submits
    course ||--o{ enrollment_request : requested
    course o|--o{ course : prerequisite
    sys_account ||--o| student : binds_exclusively
    sys_account ||--o| teacher : binds_exclusively
    sys_account ||--o{ sys_account_role : owns
    sys_role ||--o{ sys_account_role : grants
    sys_account o|--o{ sys_audit_log : acts
    enrollment_window {
        TINYINT window_id PK
        DATETIME opens_at
        DATETIME closes_at
    }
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

### teacher / teacher_course

| 表.字段 | 类型 | 约束与用途 |
|---|---|---|
| teacher.teacher_id | BIGINT UNSIGNED，自增 | PK |
| teacher.tname | VARCHAR(50) | trim后非空 |
| teacher.tdept | VARCHAR(50) | trim后非空 |
| teacher.account_id | BIGINT UNSIGNED | UNIQUE |
| teacher.profile_kind | VARCHAR(7)，ascii_bin，默认TEACHER | CHECK恒为TEACHER，与account_id复合FK指向账号 |
| teacher_course.teacher_id | BIGINT UNSIGNED | 复合 PK 第一列，FK 教师 |
| teacher_course.cno | BIGINT UNSIGNED | 复合 PK 第二列，FK 课程 |

同一门课允许多位任课教师，任课教师共享该课程范围。旧 `teacher_class` 保留两个历史 ID 和联合主键，V3 移除外键，运行账号没有访问权限。

### enrollment_window / enrollment_request

| 字段 | MySQL 类型 | 约束和用途 |
|---|---|---|
| enrollment_window.window_id | TINYINT UNSIGNED | 固定主键 1 |
| enrollment_window.opens_at | DATETIME(6) | 选课开始，UTC，可空 |
| enrollment_window.closes_at | DATETIME(6) | 选课结束，UTC，可空。要求均空或开始严格早于结束 |
| enrollment_request.request_id | BIGINT UNSIGNED | 自增主键 |
| enrollment_request.sno | BIGINT UNSIGNED | 非空，FK 到 student |
| enrollment_request.cno | BIGINT UNSIGNED | 非空，FK 到 course |
| enrollment_request.status | VARCHAR(8) ASCII/BINARY | PENDING、APPROVED 或 REJECTED，默认 PENDING |
| enrollment_request.requested_at | DATETIME(6) | 非空，提交时间 |
| enrollment_request.decided_at | DATETIME(6) | 待审核时为空，处理后非空 |
| enrollment_request.pending_slot | TINYINT UNSIGNED | 生成列，PENDING 时为 1，其他状态为 NULL |

唯一索引 (sno,cno,pending_slot) 限制同一学生同一课程最多一条待审核申请。批准后才写入 SC，拒绝或再次申请都保留历史。学生及教师学院在表单和 Service 限为计算机学院、生物学院；历史学院文本保留，编辑保存时明确选择。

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

业务外键均 ON UPDATE RESTRICT。student→class、student/teacher→account、sc→student/course、teacher_course→teacher/course、enrollment_request→student/course、course→course、account_role→account/role 均 ON DELETE RESTRICT。仅 audit.actor→account 使用 SET NULL。被引用的记录删除时返回 409 并提示原因。移除正式选课同时移除该条成绩，已审核申请保留，管理界面要求二次确认。

## 索引与成本

| 索引 | 服务查询 | 成本/避免重复 |
|---|---|---|
| 全部PK/UNIQUE | 定位、候选键、实体完整性 | 每次写入维护B树；不重复给主键建普通索引 |
| uq_account_profile | 复合FK父键 | account_id本已唯一，但需包含判别列供FK，这是有目的的额外索引 |
| student/teacher UNIQUE(account_id)与ix_*_profile(account_id,profile_kind) | 账号一对一及复合FK子键 | 前者保证同类型一人一账号，后者让数据库检查判别FK；不是误称完全重复索引 |
| ix_student_class / ix_student_dept | 按班级、院系筛选 | 院系低基数效果依数据分布，尚无真实规模EXPLAIN证据 |
| ix_teacher_course_course | 课程反查任课教师 | teacher_id 由联合 PK 左前缀覆盖 |
| ix_enrollment_request_course | 按课程和状态查询申请 | 服务教师审核列表与待处理计数 |
| uq_pending_request | 学生、课程及待处理状态 | 唯一性约束，兼顾学生申请查询 |
| ix_sc_course | 课程选课统计与外键 | sno已由联合PK覆盖 |
| ix_course_prerequisite | 找后续课、FK删除保护 | 课程写入维护成本 |
| ix_account_role_role | 按角色找账号，管理员计数 | account_id由联合PK覆盖 |
| ix_audit_created / ix_audit_actor | 时间分页/按操作人筛选 | 日志插入多维护两个索引，未为任意JSON字段建索引 |

LIKE '%词%'一般不受普通B树有效加速；一期小数据分页，不声称索引优化了全文包含搜索。不引入全文搜索服务。将来先收集慢查询/EXPLAIN再增加复合索引。

## 事务、隔离和并发

Service @Transactional；默认MySQL REPEATABLE READ，授权/防环等需要最新状态的地方用显式锁定当前读，避免一致性快照读到旧关系。管理者写操作先锁固定 ADMIN 行，再复核并锁定发起账号。档案转绑的两个目标账号按 ID 升序加锁。课程依赖使用当前读。该策略降低并发冲突分析成本，但会串行化管理写入。事务不等待用户输入，不自动重放写请求。

| 操作 | 同事务写入/检查 |
|---|---|
| 新学生/教师 | 账号、类型、档案、角色、成功审计，任一步失败回滚全部 |
| 首管理员 | 锁ADMIN角色，查无任何ADMIN、插账号、角色、审计 |
| 角色/启停变化 | 先ADMIN锚，再按ID锁账号、当前读校验最后ACTIVE管理员、更新auth_version和审计，防并发归零 |
| 绑定/密码/TOTP变化 | 需要系统锚时先锁锚，再锁账号、校验绑定、更新auth_version与审计；解绑须转绑替代账号或明确删除无引用档案，不能违反account_id NOT NULL |
| 选课时段与提交 | 先锁 ADMIN 锚，按数据库时间检查 [开始, 结束)，再检查本人、先修及重复，写申请和审计 |
| 审核与成绩 | 同一锚锁下检查授课范围及申请状态，批准时复查先修并原子写 SC、申请状态、审计。成绩条件更新校验旧值 |
| 教师课程分配 | 同一锚锁下按课程 FK 校验并原子替换授课关系，写入审计 |
| 课程图变化 | 锁ADMIN锚、当前读遍历、写课程、审计 |
| 失败审计 | 原事务回滚以后独立短事务；不能期待回滚事务保留日志 |

数据库不校验角色与档案的完整业务一致性、不校验MFA算法、不保证任意SQL多步防环；这是明确的Service边界。TOTP步数与状态CHECK只是防误写，auth_version只是会话失效实现基础。

## 典型SQL与课程概念映射

以下 `?` 必须用JdbcTemplate绑定，不是字符串替换示例。Repository只投影页面需要的字段。

```sql
-- 选择+投影：学生本人，身份来自Session
SELECT sno,sname,ssex,sage,sdept,class_id FROM student WHERE account_id=?;
-- 连接：任课教师查询课程中已有正式选课记录的学生和成绩
SELECT sc.sno,s.sname,c.cno,c.cname,sc.grade
FROM teacher t JOIN teacher_course tc USING(teacher_id)
JOIN course c USING(cno) JOIN sc USING(cno) JOIN student s USING(sno)
WHERE t.account_id=? AND c.cno=?
ORDER BY sc.sno LIMIT ? OFFSET ?;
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

概念层为本章 ER，逻辑层为十二张业务表，外模式为按角色划分的 DTO 与 API，内模式由 InnoDB 索引与存储承担。隔离的测试实例用于验证约束、迁移和业务协议。

## 迁移和恢复边界

V1 创建历史十表，V2 初始化固定角色。V3 增加课程授课关系、选课时段及申请，保留已有 SC 记录与旧带班数据。旧授课信息不可推断，管理者需手动分配课程。V3 更新后由 DBA 重新执行 `database/runtime-grants.sql`，统一启动脚本会自动处理。Flyway clean 禁用。MySQL DDL 可隐式提交，迁移中断时先核对历史和实际结构，再做前向修复。测试脚本使用独立数据库和合成记录。
