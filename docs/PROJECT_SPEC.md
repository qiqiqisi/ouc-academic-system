# 项目规格与阶段边界

日期：2026-11-15。本文所有产品、架构、API 与视觉安排均为项目设计决策。课程知识依据以根 AGENTS.md 第 2 节为准，未读取的教材题目不补写。

## 定位、范围与当前实现

OUC 教务管理系统是数据库系统课程的非官方合成数据演示项目。目标是展示十表关系、显式 SQL、事务和服务端数据隔离。当前只有规范、设计、Flyway 迁移与验证工具；无可用登录、管理员初始化、CRUD 或角色切换后端。已有 `ouc-academic-system/` 为用户未提交模板，不能视为业务前端。

管理者负责档案、班级、课程、先修、教师班级分配、账号角色、选课成绩与审计。教师只能阅读自己负责班级；学生只能阅读自己。无公开注册，无教师改分、学生选退课、排课、学期/重修、论坛、OAuth、移动端、微服务、Redis、消息队列。成绩可为空；删除被引用数据失败并说明关联原因，绝不自动清空选课。课程最多一个直接先修；不表达多个先修的 AND/OR，若将来需要需另立迁移。

## 权限与页面

| 当前角色 | 页面 | 查询范围 | 写入 |
|---|---|---|---|
| ADMIN | 总览、学生、教师、班级、课程、选课与成绩、账号、安全审计 | 全局 | 除审计改删/账号物理删除外的既定管理功能 |
| TEACHER | 我的资料、我的班级、班级学生、学生课程成绩 | `account→teacher→teacher_class→student→sc` | 无 |
| STUDENT | 我的资料、我的班级、班级教师、我的课程成绩 | `account→student`，从该班级查询必要教师字段 | 无 |
| 公共受限状态 | 登录、改密、TOTP 绑定/验证、退出、无权限/错误 | 仅本人认证流程 | 无业务写入 |

教师未分配班级时显示“尚未分配班级，请联系管理者”。学生无档案或账号角色不匹配时拒绝并联系管理者，不返回空对象冒充正常身份。教师班级 API 越界返回 403；学生只提供 `/me` 路径，不允许传任意学号。角色切换仅后端已有角色，当前角色权限与全部角色分开。

## 关键流程与一致性

1. 创建学生/教师：管理员提交档案及新账号或既有账号 ID；锁账号（新账号直接插入）、校验唯一和另一类型、设置 profile_kind、插入档案、分配相应角色、审计，同一事务提交。用户名冲突返回 409，无残留账号。已有档案账号只能附加 ADMIN，不能再附加另一业务角色。
2. 分配角色/绑定：先系统锚、再按账号升序锁；STUDENT/TEACHER角色必须有同类真实档案，未绑定账号可无角色；不可同时拥有两业务角色。档案account_id始终NOT NULL，因此“解绑”不能留下无账号档案：已有档案须通过replacementAccountId原子转绑另一空闲账号，或先按领域删除接口明确处理关联并删除档案；NONE对本来无档案账号可幂等。转绑同步两账号的类型/业务角色/auth_version与审计，保留学号/教师ID及其关系，不能静默删SC或teacher_class。所有角色/启停变更先锁固定ADMIN角色行，当前读核对最后一个ACTIVE管理员，防并发各自通过计数后同时撤销。
3. 课程：先锁固定 ADMIN 元数据行，再查当前先修链和更新；缺失课程、自环、多步环拒绝。变更失败全回滚。该锁协议必须迁入 Service，不是 FK 自动完成多步防环。
4. 选课/成绩：学生与课程存在；复合主键防重复。grade=null 是“未录入”，0 是实得零分，平均分 AVG 自然排除 NULL，展示同时给出已录入数量。成绩 0–100，至多两位小数；学分 0.1–99.9，至多一位小数，Service 禁止静默舍入。
5. 审计：成功与业务同事务；失败在回滚后独立事务。多标签页角色切换会影响共享 Session，收到 403/角色版本变化时清空数据并刷新身份；禁止继续显示旧角色缓存。

## API 契约（计划，尚未开放）

成功返回 DTO 或分页 `{items,page,size,total}`；错误 `{code,message,fieldErrors?,requestId}`，不包含堆栈、SQL、秘密或他人字段。列表 page 从 0 开始，size 默认20、范围1–100，search 最长100字符；sort 为每个领域明确白名单，方向仅 asc/desc；不存在排序键返回400，不能透传列名。ID 用十进制字符串传 JSON（包括 BIGINT，避免 JavaScript 精度丢失），数据库学号/课程号九位。Java 内部 ID 使用 long 并限制 <=Long.MAX_VALUE，不使用负数哨兵。时间输出 ISO8601 UTC，中文界面转换上海时区。

| 方法及路径 | 请求/响应或语义 | 前置条件 |
|---|---|---|
| GET /api/auth/csrf | `{token,headerName}`，no-store | 匿名也可，初始化受保护 Session |
| POST /api/auth/login | `{username,password}` → `{state,roles?,activeRole?}` | CSRF、限流；未完全认证不返回业务资料 |
| POST /api/auth/mfa/verify | `{code}` → 身份摘要 | 受限 Session，TOTP 6 位，30秒步 |
| POST /api/auth/totp/enroll | 无正文 → `{secret,otpauthUri}` | 首次受限流程或近期完整认证；响应no-store |
| POST /api/auth/totp/verify-enrollment | `{code}` → 身份摘要 | 校验绑定密钥，消费时间步 |
| POST /api/auth/password/change | `{currentPassword,newPassword}` →204 | 本人或规定的首次改密状态 |
| GET /api/auth/me | `{accountId,username,roles,activeRole,state}` | Session；不返回档案内部认证字段 |
| POST /api/auth/role | `{role}` → 身份摘要 | 已完整认证，角色已授予且绑定一致 |
| POST /api/auth/logout | →204 | CSRF，Session失效，重复退出可204 |
| GET /api/admin/dashboard | 学生/教师/班级/课程/选课数量、已评分数量 | 当前ADMIN且完成MFA |
| GET/POST /api/admin/students | 分页 / `{sno,sname,ssex,sage,sdept,classId,account}` →201 | account为`{existingAccountId}`或`{username,temporaryPassword}`二选一 |
| GET/PUT/DELETE /api/admin/students/{sno} | 详情/更新非主键字段/删除→204 | ADMIN，外键冲突409；账号停用另行明确操作 |
| GET/POST /api/admin/teachers | 分页 / `{tname,tdept,account}` →201 | 同学生账号契约 |
| GET/PUT/DELETE /api/admin/teachers/{teacherId} | 详情/资料更新/删除 | ADMIN，分配关系存在时删除409 |
| GET/POST /api/admin/classes | 分页 / `{className,enrollmentYear}` | ADMIN |
| GET/PUT/DELETE /api/admin/classes/{classId} | 详情/更新/删除 | ADMIN，关联学生/教师时删除409 |
| GET/POST /api/admin/courses | 分页 / `{cno,cname,cpno?,ccredit}` | ADMIN，防环锁 |
| GET/PUT/DELETE /api/admin/courses/{cno} | 详情/更新/删除 | ADMIN，主键不可改；关联选课/先修409 |
| PUT /api/admin/teachers/{teacherId}/classes | `{classIds:[...]}`完整替换，去重并限制100 | ADMIN，教师/班级存在，同事务审计 |
| GET/POST /api/admin/enrollments | 分页 / `{sno,cno}`→201 | ADMIN；重复409 |
| PATCH /api/admin/enrollments/{sno}/{cno} | `{grade:number\|null,expectedGrade:number\|null}` | ADMIN；条件更新，旧值不匹配409，避免静默覆盖 |
| DELETE /api/admin/enrollments/{sno}/{cno} | 删除选课及成绩→204 | ADMIN，二次确认，完整审计 |
| GET/POST /api/admin/accounts | 分页 / `{username,temporaryPassword,roles}` | ADMIN；学生/教师角色须走档案创建或随后绑定事务 |
| PUT /api/admin/accounts/{accountId}/roles | `{roles:[...]}`完整替换 | ADMIN，绑定一致，保护最后管理者，版本递增 |
| PUT /api/admin/accounts/{accountId}/profile | `{kind:'STUDENT'\|'TEACHER'\|'NONE',profileId?,replacementAccountId?}` | ADMIN；锚锁后原/新账号按ID锁；NONE解绑已有档案时必传替代空闲账号，不允许留孤立档案 |
| PATCH /api/admin/accounts/{accountId}/status | `{status}`→204 | ADMIN，保护最后管理者 |
| POST /api/admin/accounts/{accountId}/reset-password | `{temporaryPassword}`→204 | ADMIN，隐藏输入，强制改密、撤会话，不返回密码 |
| GET /api/admin/audit-logs | 分页，操作/时间/结果过滤 | ADMIN；无改删接口 |
| GET /api/teacher/me | `{teacherId,tname,tdept}` | 当前TEACHER，本人绑定 |
| GET /api/teacher/classes | 班级分页 | 本人 teacher_class |
| GET /api/teacher/classes/{classId}/students | 最小学生资料分页 | 先验证该班分配，否则403 |
| GET /api/teacher/classes/{classId}/students/{sno}/courses | 本班该学生课程成绩分页 | 班级和学生同时匹配 |
| GET /api/student/me | `{sno,sname,ssex,sage,sdept}` | 当前STUDENT，服务端账号推导 |
| GET /api/student/me/class | 班名、入学年 | 本人所属班 |
| GET /api/student/me/class/teachers | 教师姓名、院系分页 | 不返回账号ID、其他班关系 |
| GET /api/student/me/courses | 课程、学分、先修、成绩分页 | 只查询本人SC |

HTTP：200读取/更新、201创建且给Location、204无正文；400参数/状态错误；401无有效认证；403当前角色/范围/MFA/CSRF不满足；404有权范围中资源不存在；409重复/引用/循环/并发冲突；429限流带Retry-After；500通用内部错误。错误码至少 VALIDATION_FAILED、AUTH_REQUIRED、ACCESS_DENIED、CSRF_INVALID、MFA_REQUIRED、PROFILE_CONFLICT、RESOURCE_REFERENCED、PREREQUISITE_CYCLE、STALE_VALUE、RATE_LIMITED。列出名称不等于已实现。

## 技术组织与目录

现有前端目录保留为 `ouc-academic-system/`。后续业务前端拟约12–18个主要文件：main/App、api、auth、Layout、LoginPage、AccountPage、AdminPage、TeacherPage、StudentPage、少量通用 Table/Form/Dialog。AdminPage 用领域配置和必要子组件分区，超过500行或职责混杂才拆；不把所有页面塞进它。若未来改名 frontend/，必须单独记录并验证 imports、脚本与 README。

后端现为 `pom.xml`、Maven Wrapper、`src/main/resources/db/migration`、`src/test/java/.../DatabaseMigrationTest.java`。生产代码下一阶段再建立 Application、SecurityConfig、Auth/Admin/Teacher/StudentController、GlobalExceptionHandler、Auth/Admin/Teacher/Student/Permission/TotpService、Account/AcademicRepository、ApiDtos、必要限流过滤器/引导命令，总计约20–25个业务文件；DTO按领域record组织，不机械每表三层。

React实际应用规则见 [VISUAL_DESIGN.md](VISUAL_DESIGN.md)：认证 Context+内存，API集中封装credentials和CSRF，领域页面按需lazy；组件内独立请求并行但等待身份授权后才查业务，不为并行越过权限依赖。取消过期请求、清空角色缓存，StrictMode下正确cleanup；不为简单派生值useEffect/memo，不为一期引入全局库或套用Next服务端规则。

## 下一阶段验收门槛

阶段2先实现并测试认证状态机、管理员引导、防重放、会话版本、CSRF/CORS和各角色拒绝测试，再进入业务API。阶段3把本轮锁协议迁入Service，并用HTTP集成测试证明并发与事务安全；SQL测试不替代API授权测试。阶段4实现中文页面；阶段5使用两项UI测试技能保存真实业务截图。完整验收覆盖AGENTS第14节；本轮结果单独见PHASE1_REVIEW，禁止把设计预览截图用作登录或CRUD完成证据。
