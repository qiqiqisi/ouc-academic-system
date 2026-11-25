# 项目规格与阶段边界

更新日期：2026-11-24。本文所有产品、架构、API 与视觉安排均为项目设计决策。课程知识依据以根 AGENTS.md 第 2 节为准，未读取的教材题目不补写。

## 定位与权限

OUC 教务管理系统是数据库系统课程的非官方合成数据演示项目。关系模式、显式 SQL、事务和服务端数据隔离是课程展示重点。公开注册、自动排课、逐教学周日历、缴费、考勤、毕业审核和真实学校系统接入不在当前范围。

| 当前角色 | 读取与写入范围 |
|---|---|
| 管理者 | 维护学院、班级、师生档案、课程目录、学期、教学班、上课地点及任课教师。设置选课与评奖窗口，审核选课、个人资料和评奖申请，管理成绩、账号、通告与审计。 |
| 教师 | 查看本人资料、授课列表、可视化课表和通告。只能查询、审核本人教学班的申请及录入该班成绩。可申请修改本人资料、籍贯、奖项和照片。 |
| 学生 | 查看本人资料、所属班级、通告、每学期选课、课表、成绩、班级排名及评奖记录。提交或撤回本人待审选课申请，发起资料变更或评奖申请。 |
| 未完成认证 | 仅登录、首次改密、TOTP 绑定/验证及退出。 |

课程目录到学院为多对多，教师到学院为多对一，学生学院由班级推导。课程学院用于展示与管理，学生可按所选学期的开课范围申请，审核权限取决于教学班的任课关系。

## 关键流程与一致性

1. 档案创建、账户绑定/转绑、角色维护、账号状态与审计共用原子事务。账号是否具有学生或教师角色取决于实际业务档案，互斥同时由角色检查与复合外键保证。转绑保留档案主键、既有成绩和开课关系。
2. 学期日期区间不能重叠。目录课程的直接先修关系防环。每个教学班持有学期、课程、班号和学分快照，至少一个教师及一个每周上课时段。教师、教室撞期时拒绝保存。教学班收到申请后，授课安排进入历史保留状态。
3. 学生提交需要窗口开放并通过重复选课、先修和冲突检查。待审申请可撤回，撤回保留历史并释放时段。通过审批后转为正式选课，审批与写 SC 后继表在同一事务。已同意记录的移除由管理者操作。
4. 同一教学班的任课教师或管理者可以在 0–100 范围录入分数或清空成绩。比较旧值可防止无提示覆盖。学生可按学期看成绩及加权平均分，排名使用当前班级内已经录分的学生，按两位小数后的平均分同分同名。本人查询仅返回本人排名、平均分和参评人数。
5. 资料审批前保留原档案，审批通过才更新。学生可申请变更姓名、性别、年龄、籍贯、获奖经历及照片，教师可申请姓名、籍贯、获奖经历和照片。学号、所属班级与学院由管理者维护。奖助学金须有已审核的籍贯和获奖经历。
6. 通告可发布或隐藏。评奖开放区间内学生独立申请，每轮每人一份。管理者可提前关闭和审核，学生可查看本人反馈。成功审计与业务同事务，失败审计独立落库。

## API 契约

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
| GET/POST /api/admin/students | 分页 / `{sno,sname,ssex,sage,classId,account}` →201 | account为`{existingAccountId}`或`{username,temporaryPassword}`二选一 |
| GET/PUT/DELETE /api/admin/students/{sno} | 详情/更新非主键字段/删除→204 | ADMIN，外键冲突409；账号停用另行明确操作 |
| GET/POST /api/admin/teachers | 分页 / `{tname,departmentId,account}` →201 | 同学生账号契约 |
| GET/PUT/DELETE /api/admin/teachers/{teacherId} | 详情/资料更新/删除 | ADMIN，分配关系存在时删除409 |
| GET/POST /api/admin/classes | 分页 / `{className,enrollmentYear,departmentId}` | ADMIN |
| GET/PUT/DELETE /api/admin/classes/{classId} | 详情/更新/删除 | ADMIN，关联学生时删除409 |
| GET/POST /api/admin/courses | 分页 / `{cno,cname,cpno?,ccredit,departmentIds}` | ADMIN，防环锁 |
| GET/PUT/DELETE /api/admin/courses/{cno} | 详情/更新/删除 | ADMIN，关联先修、授课、选课或申请时拒绝删除 |
| GET/POST /api/admin/departments | 学院分页 / {name} | ADMIN；GET/PUT/DELETE /api/admin/departments/{id} 提供详情、改名和删除，无引用时允许删除 |
| GET/PUT /api/admin/enrollment-window/{termId} | `{opensAt,closesAt}` UTC，均为 null 表示立即关闭。读取另含 `open,scheduled` | ADMIN |
| GET /api/admin/enrollment-requests | 申请分页，按 `status` 筛选 | ADMIN，全局 |
| PATCH /api/admin/enrollment-requests/{id} | `{status:"APPROVED"或"REJECTED"}` | ADMIN，申请待审核 |
| GET /api/admin/enrollments | 全部正式选课分页 | ADMIN |
| PATCH /api/admin/enrollments/{sno}/{offeringId} | `{grade:number\|null,expectedGrade:number\|null}` | ADMIN；条件更新，旧值不匹配409，避免静默覆盖 |
| DELETE /api/admin/enrollments/{sno}/{offeringId} | 删除选课及成绩→204 | ADMIN，二次确认，完整审计 |
| GET/POST /api/admin/accounts | 分页 / `{username,temporaryPassword,roles}` | ADMIN；学生/教师角色须走档案创建或随后绑定事务 |
| PUT /api/admin/accounts/{accountId}/roles | `{roles:[...]}`完整替换 | ADMIN，绑定一致，保护最后管理者，版本递增 |
| PUT /api/admin/accounts/{accountId}/profile | `{kind:'STUDENT'\|'TEACHER'\|'NONE',profileId?,replacementAccountId?}` | ADMIN；锚锁后原/新账号按ID锁；NONE解绑已有档案时必传替代空闲账号，不允许留孤立档案 |
| PATCH /api/admin/accounts/{accountId}/status | `{status}`→204 | ADMIN，保护最后管理者 |
| POST /api/admin/accounts/{accountId}/reset-password | `{temporaryPassword}`→204 | ADMIN，隐藏输入，强制改密、撤会话，不返回密码 |
| GET /api/admin/audit-logs | 分页，操作/时间/结果过滤 | ADMIN；无改删接口 |
| GET /api/teacher/me | `{teacherId,tname,tdept}` | 当前TEACHER，本人绑定 |
| GET /api/teacher/courses | 授课课程分页，含已选学生和待处理申请计数 | 本人授课课程 |
| GET /api/teacher/courses/{offeringId}/enrollment-requests | 该课程申请分页 | 验证授课关系 |
| GET /api/teacher/courses/{offeringId}/enrollments | 该课程正式选课和成绩分页 | 验证授课关系 |
| PATCH /api/teacher/enrollment-requests/{id} | 同意或拒绝申请 | 验证申请所属课程的授课关系 |
| PATCH /api/teacher/courses/{offeringId}/enrollments/{sno} | `{grade,expectedGrade}` | 验证授课关系并比对原成绩 |
| GET /api/student/me | `{sno,sname,ssex,sage,sdept}` | 当前STUDENT，服务端账号推导 |
| GET /api/student/me/class | 班名、入学年 | 本人所属班 |
| GET /api/student/me/courses | 课程、学分、先修、成绩分页 | 只查询本人正式选课，可传 termId |
| GET /api/student/enrollment-window/{termId} | 当前选课时段及开放状态 | 当前 STUDENT |
| GET /api/student/course-catalog | 必传 termId；教学班分页，含时段、地点、所属学院、先修课和本人申请资格 | 当前 STUDENT |
| GET/POST /api/student/enrollment-requests | 本人申请分页／`{offeringId}` 提交后返回 201 | 提交须开放，学生身份由会话推导 |

| PATCH /api/student/enrollment-requests/{id}/withdraw | 本人待审申请转为 WITHDRAWN | 学生且本人 |
| GET /api/student/me/grade-summary | 可传 termId，返回 weightedAverage、gradedCredits、gradedCourses、classRank、classParticipants | 仅本人统计 |
| GET /api/campus/terms | 学期分页 | 三种已登录角色 |
| POST /api/admin/terms；PUT /api/admin/terms/{id} | {name,startsOn,endsOn}，日期 yyyy-MM-dd | ADMIN；日期不能重叠 |
| GET/POST /api/admin/offerings；GET/PUT/DELETE /api/admin/offerings/{id} | 可按 termId 或 teacherId 查；写入 {termId,cno,section,teacherIds,slots}，slot 包含 weekday、startMinute、endMinute、location | ADMIN |
| GET /api/teacher/courses/{offeringId} | 教学班、学期及上课时段 | 本人授课 |
| GET/POST /api/campus/profile-requests | 本人申请分页 / {name,sex?,age?,hometown?,honors?,photoAction,photo?}，photo 为 Base64 编码的 JPEG 或 PNG | 教师或学生写本人，读取管理员可全局 |
| GET /api/campus/profile-photo | 已审核照片，JPEG，no-store | 学生或教师本人 |
| GET /api/admin/profile-requests；PATCH /api/admin/profile-requests/{id} | 全局分页；{status,note?} 审核 | ADMIN，待审才能处理 |
| GET /api/admin/profile-requests/{id}/photo | 待审原料的 JPEG 副本 | ADMIN，处理后不可读取 |
| GET /api/campus/notices；GET /api/campus/notices/{id} | 通告列表按 category 筛选；详情 | 已登录角色，隐藏通告仅管理者 |
| GET/POST /api/admin/notices；PUT /api/admin/notices/{id} | {category,title,body,visible} | ADMIN |
| GET /api/campus/award-rounds；POST /api/admin/award-rounds；PUT /api/admin/award-rounds/{id} | {termId,category,title,description,opensAt,closesAt,closed} | 项目可查询，仅 ADMIN 写入 |
| GET/POST /api/student/award-applications | 本人申请分页；{roundId,statement} | 当前学生，窗口开放，奖助学金校验已批准档案 |
| GET /api/admin/award-applications；PATCH /api/admin/award-applications/{id} | 全局分页；{status,note?} 审核 | ADMIN |

HTTP 状态为 200 读取或更新、201 创建、204 无正文、400 参数错误、401 无有效认证、403 角色或授权范围不符、404 记录缺失、409 业务冲突、429 限流、503 数据库暂不可用。新增 409 包含 ENROLLMENT_CLOSED、PREREQUISITE_REQUIRED、ALREADY_ENROLLED、REQUEST_PENDING、REQUEST_DECIDED。申请列表的 `status` 接受 PENDING、APPROVED、REJECTED、WITHDRAWN。管理者选课详情路径为 `GET /api/admin/enrollments/{sno}/{offeringId}`。

## 技术组织与目录

前端保留 `ouc-academic-system/`，入口 `App.tsx` 负责会话和导航，`AuthScreens.tsx` 负责登录与改密，`AdminPage.tsx` / `AdminForms.tsx` 负责管理表格和表单，`RolePages.tsx` 负责教师和学生入口，`EnrollmentPages.tsx` 负责选课及录分。API 在 `api.ts` 集中处理 Cookie、CSRF 与错误。角色页面按需加载，请求离开页面时取消。

后端从 `Application.java` 启动，认证、当前角色及独立审计由 Spring Security、AuthService 与事务服务承担。所有数据库访问通过 JdbcTemplate。核心 SQL 查询的范围、搜索及排序映射在 AcademicData，业务写入在 AdminRecords 和 EnrollmentWorkflow。Flyway 按序迁移 V1–V6。

## 验收

阶段 0/1 报告记录旧版本的迁移和设计预览。运行命令、业务测试范围与遗留项目见 [实现与验收报告](IMPLEMENTATION_REVIEW.md)。
