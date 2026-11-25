# OUC 教务管理系统实现与验收报告

项目为数据库课程的非官方演示。关系模型和技术栈由项目设计。原 [阶段 0/1 报告](PHASE1_REVIEW.md) 保留早期数据库试验及设计预览。

## 2026-11-24 学期开课、可视化课表和评奖验收

本轮新增 V4–V6 Flyway 迁移，形成 20 张业务表。课程与学期教学班分开，课程支持多学院归属，学生的学院通过其行政班确定。题目原件及学校官方数据未作为数据源。演示内容均为合成数据。

| 检查 | 实际结果 |
|---|---|
| MySQL Community Server 9.1.0 | 101 项测试通过，失败、错误、跳过均为 0。低权限迁移账号从含 V3 合成历史数据的数据库升级，保留旧成绩与申请、拆分跨学院班级、复制授课与课程学院。运行身份的表和列权限、复合键、FK、CHECK 和记录保留均有直接 SQL 证据。 |
| 从空库启动 | Spring Boot、Vite、MySQL 在隔离端口运行，Flyway V1–V6 全部成功。执行迁移、info、validate 和重复 migrate，结果无待迁移项。 |
| Playwright Chromium 145.0.7632.6 | 15 组场景全部通过。覆盖开课表单、课程多学院配置、教室和教师冲突、相邻时间、授课范围、待审撤回、教师审核和录分、跨学期课表、同班并列与跨班隔离、资料照片、奖助学金前置资料、公示和账号权限。详情见 [浏览器结果](screenshots/semester/browser-results.json)。 |
| 演示资料 | 验证库运行导入，第二次运行识别已存在，查询 24 个演示师生账号。第一次常规 `-Demo` 启动由操作者输入自己的临时密码，验证过程使用生成的临时值。 |
| 工程和文档 | 前端 build、lint 与结构检查通过。检查脚本同步 ER、迁移版本、字段覆盖、文档链接和基本配色对比，共 20 项。 |

命令在仓库根目录运行。当前机器使用已安装的 Maven 缓存启动，正式跑测使用回环地址上的隔离 MySQL。

```powershell
$env:MAVEN_ARGS='-o -Dmaven.repo.local=D:\ouc-academic-system\.local\maven-repository'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-database.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -Verify -Demo -FrontPort 15225 -ApiPort 18225 -MySqlPort 13425
.\.local\venv\Scripts\python.exe scripts/check-project.py
Set-Location .\ouc-academic-system
npm.cmd run build
npm.cmd run lint
```

| 公开演示截图 | 已验证动作 |
|---|---|
| [登录页](screenshots/semester/login.png) | 展示用户提供的校园照片，无账号或密码 |
| [管理者开课](screenshots/semester/admin-teaching.png) | 从教师入口创建教学班 |
| [教师审核](screenshots/semester/teacher-enrollment-review.png) · [录入成绩](screenshots/semester/teacher-grades.png) | 当前教师看到本人班级并处理申请及成绩 |
| [教师桌面课表](screenshots/semester/teacher-timetable.png) · [学生手机课表](screenshots/semester/student-timetable.png) | 同一教务数据的周网格和响应式日程 |
| [学生班内排名](screenshots/semester/student-class-rank.png) · [选课目录](screenshots/semester/student-enrollment.png) | 查看本人加权平均和排名，目录标识先修要求 |
| [个人资料](screenshots/semester/student-profile.png) · [校园通告](screenshots/semester/student-notice.png) | 审核后才显示资料照片，发布通告由学生查看 |

从受限终端直接建立 Java 到 MySQL 的回环连接曾失败，授权运行同一隔离脚本后通过。早期浏览器脚本在选择器和对话框等待上有失败，修正后完整复跑。原工作库本轮未迁移。学校生产系统接入和真实用户数据未执行。课程以学期固定周时段显示，教学班已有申请后锁定开课信息。完整数据取舍与恢复范围见 [D18–D21](DECISIONS.md#d18-学期教学班与冲突校验)。

## 2026-11-21 选课与授课验收

新版采用 V3。管理者设置选课区间，学生本人提交，任课教师或管理者处理申请。所有状态由数据库持久化，批准才建立正式选课。先修判断在提交与批准时各执行一次。任课教师只对授课范围有查询、审核和录分权限。旧正式选课、成绩和教师带班历史经迁移保留。

| 实际运行 | 验收重点 |
|---|---|
| `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\test-database.ps1` | 101 项通过，0 失败、0 错误、0 跳过。包含 V2 有数据升级、约束、权限撤销、全新 V1–V3 和重复迁移 |
| `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\run-local.ps1 -Verify -FrontPort 15174 -ApiPort 18181 -MySqlPort 13393` | 15 组 Chromium 场景通过，覆盖开放前和自动结束后的拒绝、关闭后审核、两类审核人、先修校验、同一申请重复处理、跨课程隔离和成绩读写 |
| `npm.cmd run build`、`npm.cmd run lint` | TypeScript、Vite 与 ESLint 通过 |
| `python.exe scripts\check-project.py` | 20 项通过，包含业务表数、13 个活动外键、完整字段 ER、链接与视觉对比度 |

测试使用独立数据库和合成数据。工具沙箱内的 JDBC TLS 连接中断，隔离业务复测经批准在沙箱外执行，沿用原 TLS 配置。由本机 Maven 依赖缓存离线构建项目。当前验证环境为 Windows、Java 19、MySQL 9.1.0 和 Chromium 145.0.7632.6。

[Chromium 验收结果](screenshots/enrollment/browser-results.json) · [管理者选课审核](screenshots/enrollment/admin-enrollment-review.png) · [教师授课课程](screenshots/enrollment/teacher-courses.png) · [教师审核](screenshots/enrollment/teacher-enrollment-review.png) · [教师成绩](screenshots/enrollment/teacher-grades.png) · [学生先修限制](screenshots/enrollment/student-enrollment.png) · [学生申请历史](screenshots/enrollment/student-request-history.png) · [学生正式课程与成绩](screenshots/enrollment/student-mobile.png)

### 实验报告补拍顺序

| 入口 | 拍摄证据 |
|---|---|
| PowerShell 启动脚本 | Flyway 显示 V3 成功或库已是 V3，前端地址打印完成 |
| 管理者 → 学生管理、教师管理、班级管理 | 新建或编辑表单显示两个学院选项，教师分配选择课程，班级列表显示学生人数 |
| 管理者 → 选课审核 | 开放区间、关闭后的状态及处理中列表，审核操作和结果 |
| 学生 → 申请选课、我的选课申请 | 开启前或关闭后无法申请，先修未选时受阻，提交后处理中，同意或拒绝后的状态 |
| 教师 → 我的授课课程 → 查看选课与成绩 | 仅本人授课，审核申请、录分保存；另一门课程的请求返回 403 可引用测试记录 |
| 学生 → 我的课程与成绩；管理者 → 选课与成绩、安全审计 | 学生能看到教师录入的分数，管理者有正式记录和审核、录分日志 |

报告展示合成学号、姓名、成绩。个人实测图片中的账号标识、真实资料和验证器秘密需要遮挡或替换成合成证据。

## 2026-11-20 首版业务验收记录

以下为首版业务实现与历史截图。选课、教师权限及表结构以本页的 2026-11-21 验收为准。

## 排查结论

| 原现象 | 定位 | 当前处理 |
|---|---|---|
| 18731 打开后只能预览页面 | Python 仅提供 `docs/design-preview.html` 等静态文件 | 保留作阶段 1 的界面设计证据。正式业务使用根 README 的启动命令 |
| Vite 首页只有占位文字 | 原 `src/App.tsx` 没有身份、表单和业务 API | 接入真实登录、权限、表格和三种角色的工作流。Vite 代理同源 `/api` |
| 原后端目录无法提供 HTTP 登录 | 旧 Maven 项目只有 SQL 迁移和数据库测试 | 新增 Spring Boot 3.5.16 应用、权限校验、JdbcTemplate 查询和事务 |
| 单独启动三个服务配置繁琐 | 需要 MySQL 身份、迁移、管理员和前后端端口 | 新增 Windows 启动脚本，独立实例默认使用 13392，首次由操作人设定管理者账号。已配置实例使用同一数据目录 |

## 功能与数据库课程的对应

| 流程 | 实现 |
|---|---|
| 登录、改密和角色切换 | Spring Security、服务端 Session、CSRF、Argon2id、管理员 TOTP、会话版本和后端当前角色。多角色账号仍完成管理员认证 |
| 学生、教师、班级和课程管理 | 主键稳定，依赖记录受外键限制。建立档案、账号及角色在一个事务提交。用账号类型与复合外键保证学生和教师档案互斥 |
| 课程先修 | 同一课程表自关联。对管理写入取固定角色行锁，在事务内遍历依赖并拒绝多步环 |
| 教师分配和选课 | `teacher_class`、`sc` 联合主键形成两个多对多关系。移除关联前有确认 |
| 成绩 | `NULL` 对应未录入，零分保留。更新附带旧值，让并发修改冲突可见。仪表盘统计录入数和已录入成绩平均分 |
| 教师与学生的权限 | 教师查询在 SQL 约束账号、负责班级和学生。学生查询从当前账号推导本人档案。界面菜单随当前角色变化 |
| 安全审计 | 业务成功操作与数据同事务，规定的失败操作在回滚后独立记录。日志摘要避免存储密码、验证码及成绩内容 |

表结构及所有字段见 [数据库设计](DATABASE_DESIGN.md)，业务接口见 [项目规格](PROJECT_SPEC.md)，安全流程见 [安全设计](SECURITY_DESIGN.md)，工程调整见 [D15、D16](DECISIONS.md#d15-2026-11-20-正式应用与隔离的本地启动)。

## 实际运行和检查

正式启动和复跑命令见 [项目 README](../README.md)。浏览器脚本创建合成数据，通过 Chromium 操作 React 页面，并向实际 Spring Boot 服务发送权限与一致性检查。数据库为隔离的 MySQL 9.1.0，运行账号使用已限定权限，Flyway 通过独立身份从空库应用 V1/V2。

| 实际运行 | 结果 |
|---|---|
| `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\test-database.ps1` | 92 项通过，0 失败、0 错误、0 跳过。V1/V2 迁移成功，重复迁移确认已是最新 |
| `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\run-local.ps1 -Verify -FrontPort 15174 -ApiPort 18181 -MySqlPort 13393` | Chromium 145.0.7632.6，12 组端到端场景通过，包含登录与 MFA、管理写入、活动角色、教师和学生隔离、分页搜索、删除确认、键盘焦点、账号停用锁定与重置 |
| `npm.cmd run build` 与 `npm.cmd run lint` | TypeScript、Vite 构建及 ESLint 通过 |
| `.local\venv\Scripts\python.exe scripts\check-project.py` | 19 项通过，覆盖文档链接、十表和 ER 字段、外键、固定版本、设计决策编号及界面配色 |
| `.local\venv\Scripts\python.exe scripts\run-preview-tests.py` | 历史设计预览的 16 项检查通过 |

实测截图：[登录](screenshots/business/login.png)、[管理者总览](screenshots/business/admin-dashboard.png)、[学生管理](screenshots/business/admin-students.png)、[选课与成绩](screenshots/business/admin-grades.png)、[教师班级](screenshots/business/teacher-classes.png)、[教师查看成绩](screenshots/business/teacher-grades.png)、[学生手机端](screenshots/business/student-mobile.png)。截图来自隔离数据库中的合成数据，已遮挡界面中的测试账号标识。逐组结果见 [Chromium 验收记录](screenshots/business/browser-results.json)。

界面审查覆盖原生控件标签、键盘焦点、桌面与窄屏布局、空态、异步结果和确认交互。工作台输入边框对白底对比度为 3.52:1，主按钮背景对白字为 7.38:1。参照 [Web Interface Guidelines](https://raw.githubusercontent.com/vercel-labs/web-interface-guidelines/main/command.md)。

## 过程中的问题

- 首轮启动通过，错误登录暴露出 Spring JDBC 存储库代理的字段访问问题。代理对象的实例字段未初始化，直接访问造成运行时异常。改为调用存储库方法，复跑时正确返回认证错误并写入失败审计。
- Windows 的 Oracle Java 转发程序派生了实际 JVM，首轮失败退出后仍占用端口。根据日志核对并关闭测试进程，改为直接启动 JDK 实际可执行文件，由启动脚本跟踪句柄并等待关闭。最终测试端口均已释放，本机 MySQL91 服务仍在运行。
- 浏览器截图显示窄屏导航占据过多高度，键盘补测发现 `Esc` 取消时焦点没有回到原按钮。收紧窄屏布局、加强输入边界对比度，并在取消时显式恢复焦点，最终复验通过。

## 已知边界

- 验收环境为当前 Windows 机器。其他机器的首次安装、生产 HTTPS 终止、负载测试以及管理员验证器遗失恢复没有完成验收。
- 安全检查覆盖报告所列本地场景。管理员需要保留绑定后的验证器。
- 表格筛选和分页在当前页面内保存，刷新恢复初始筛选。界面使用原生表单与对话框，沿用原构建目录与锁文件。
- 项目的第一版范围与课程原始材料边界见 [项目规范](../AGENTS.md)。
