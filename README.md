# OUC 教务管理系统

数据库系统课程背景下的**非官方教学演示项目**，不是中国海洋大学官方教务系统，不代表学校立场。教务业务、十张表及技术栈均为项目设计决策，不能说成教师指定要求；仅使用合成数据。

当前是阶段0/1：设计、Flyway迁移和验证工具。**没有可用业务后端、真实登录、管理员初始化CLI或完整React页面。** 下文明确区分现有可执行工具与后续实现安排；不能按本文启动完整系统。实际结果见[阶段审查报告](docs/PHASE1_REVIEW.md)。

## 文档和架构

- [规格、角色矩阵、完整计划API及目录](docs/PROJECT_SPEC.md)
- [全部字段、主外键、约束、索引、事务、SQL及ER图](docs/DATABASE_DESIGN.md)
- [认证、TOTP、Session、CSRF、CORS、限流和审计](docs/SECURITY_DESIGN.md)
- [14项设计问题及修正的优缺点和迁移影响](docs/DECISIONS.md)
- [视觉与React方案](docs/VISUAL_DESIGN.md)、[可交互设计预览](docs/design-preview.html)

```mermaid
flowchart LR
    B[React / Vite 浏览器] -->|JSON / Cookie / CSRF| S[Spring Boot / Security]
    S --> J[Service事务 / JdbcTemplate显式SQL]
    J --> M[(MySQL InnoDB)]
    F[独立Flyway迁移身份] --> M
```

这是目标架构。当前backend/pom.xml是数据库验证工程，没有Spring Boot应用。保留单体，不使用JPA、Redis、消息队列。

| 技术 | 基线与当前状态 |
|---|---|
| JDK | 19；本机Oracle Java19+36，非LTS；保留基线，未来建议另立决策升级受维护LTS |
| Node/npm | 要求Node22.20+；实测24.18.0 / 11.16.0 |
| MySQL | 9.1.0，本机该版本二进制；隔离13391端口实测，不改现有MySQL91服务 |
| Flyway/Connector/J | 固定13.12.2 / 9.1.0；旧11.7.2试跑的未验证版本警告促成调整 |
| Maven | Wrapper3.3.4、Maven3.9.11；PS5.1的空Target判定已做最小兼容修正 |
| Spring Boot | 下一阶段候选3.5.16；官方Java兼容范围包含19，本轮未做Boot运行验证 |
| 前端 | 保留React19/TS/Vite/Tailwind/shadcn配置及package-lock；修复模板阻塞后build/lint通过，仍无业务页面 |
| Playwright | Python包1.58.0、Chromium145.0.7632.6，验收独立预览与React工程占位；非业务验收 |

[Boot官方要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html)属于文档兼容性，不等于整套应用实测。[Flyway MySQL模块说明](https://documentation.red-gate.com/flyway/reference/database-driver-reference/mysql)与固定版本源码审查见阶段报告。JDK19和MySQL9.1的维护风险仍在，本轮结果不构成公网部署建议。

## 角色和数据库

| 范围 | 管理者 | 教师 | 学生 |
|---|---|---|---|
| 档案、班级、课程、选课、成绩 | 全局管理 | 本人负责班级只读 | 本人及必要关联只读 |
| 教师班级分配 | 管理 | 本人关系只读 | 本班教师只读 |
| 账号与角色 | 管理，保护最后管理者 | 本人账号 | 本人账号 |
| 审计 | 读取，无改删接口 | 否 | 否 |
| 本人改密/退出 | 是，登录强制TOTP | 是 | 是 |

无公开注册；教师不改分，学生不选退课。多角色后端切换，当前角色单值；含ADMIN的账号所有入口都须MFA。本人学号/教师ID从Session账号推导，不信前端授权参数。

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

| 表 | 主要字段与约束，全部类型见DATABASE_DESIGN |
|---|---|
| student | sno九位PK；姓名、性别、年龄、院系、班级FK、账号UNIQUE、类型复合FK |
| teacher | teacher_id PK；姓名、院系、账号UNIQUE、类型复合FK |
| academic_class | class_id PK；班名+入学年UNIQUE，年份1900–2100 |
| course | cno九位PK；名称、cpno自关联FK不自指、学分>0 |
| sc | (sno,cno)联合PK、两FK，grade NULL或0–100 |
| teacher_class | (teacher_id,class_id)联合PK、两FK |
| sys_account | account_id PK、username UNIQUE、密码哈希、状态、类型、改密、TOTP、版本、锁定、时间 |
| sys_role | role_id PK、role_code UNIQUE+三角色CHECK、名称、说明 |
| sys_account_role | (account_id,role_id)联合PK、两FK |
| sys_audit_log | audit_id PK、可空操作人FK、操作、目标、结果、JSON摘要、可空IP、时间 |

共十张业务表，另有Flyway历史表。档案互斥由类型判别+CHECK+复合FK保证；角色与真实档案一致性仍由Service维护。核心FK均RESTRICT，无级联删除；仅审计操作人SET NULL保留历史。多步先修防环依赖Service串行锁，不能声称普通FK能实现。成功审计和业务同事务；失败审计在回滚后独立写。索引用途、成本与事务锁序见数据库文档。

## Windows 10/11准备与版本检查

安装Git、JDK19（不是仅JRE）、Node22.20+、MySQL Community Server9.1.0；不需要全局Maven。若使用其他Java/MySQL版本需记录差异并另验，不能冒称9.1测试。

在项目根PowerShell逐条执行：

```powershell
Get-Location
java -version
javac -version
node -v
npm.cmd -v
& 'C:\Program Files\MySQL\MySQL Server 9.1\bin\mysql.exe' --version
git --version
```

Java未找到：将实际JDK目录赋给`$env:JAVA_HOME`，再`$env:Path="$env:JAVA_HOME\bin;$env:Path"`，重新检查。Node安装后新开终端，`Get-Command node,npm.cmd`确认路径。MySQL示例路径按本机安装位置调整；服务存在不等于bin已加PATH。PowerShell禁npm.ps1时用npm.cmd/npx.cmd，不必全局放开策略；下面脚本用进程级Bypass，不永久更改策略。

## 当前可执行：技能与隔离数据库测试

四技能位于.agents/skills，来源锁定见skills-lock.json；本轮已读取并实际用于方案/审查/浏览器。新会话可发现技能。需要重装时：

```powershell
npx.cmd skills add anthropics/skills --skill frontend-design -a codex -y
npx.cmd skills add vercel-labs/agent-skills --skill vercel-react-best-practices -a codex -y
npx.cmd skills add vercel-labs/agent-skills --skill web-design-guidelines -a codex -y
npx.cmd skills add anthropics/skills --skill webapp-testing -a codex -y
npx.cmd skills list
```

推荐先在根目录运行：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\test-database.ps1
```

可传`-MySqlHome`指定安装目录。脚本使用13391；端口已占用就失败，不结束他人进程。每次在.local/mysql-时间戳建全新数据目录及ouc_verify_时间戳数据库，仅对新实例初始化临时空密码并立即随机化root；不连接3306、不读取或更改已有服务密码。测试root仅用于隔离验证，不是正常应用身份。结束关闭自己启动的mysqld，失败日志与目录留在忽略目录。

需要Java19、MySQL9.1二进制、联网下载Maven固定依赖。测试从空库执行V1/V2、validate、重复migrate为0，验证约束、索引、事务、范围SQL及双连接锁协议；随后执行Maven的flyway:info/validate/migrate。原始结果在backend/target/surefire-reports（忽略），公开仅写脱敏汇总；XML可能包含环境变量，不能直接提交。缺TEST_DB_URL时测试必须失败，不能静默跳过或连默认数据库。

## 当前可执行：正式本机库初始化

先确认选定实例没有同名业务库。此步骤由用户主动执行，不是测试脚本对现有服务的操作。以安装时的本机数据库管理员进入交互终端，密码隐藏输入：

```powershell
& 'C:\Program Files\MySQL\MySQL Server 9.1\bin\mysql.exe' --user=root --password --default-character-set=utf8mb4
```

```sql
SOURCE database/provision.sql;
```

预期创建ouc_academic、ouc_migrator、ouc_app。MySQL随机生成并返回密码，仅在本机安全保存，不复制进Git/日志。这是数据库身份，不是应用管理员账号。若库/用户已存在应停止核查，禁止DROP覆盖。脚本仅为localhost，远端主机授权与TLS另配置。

在PowerShell设置变量；.env.example只供参考，Spring Boot和Maven不会自动读取复制出的.env：

```powershell
$env:DB_HOST='localhost'
$env:DB_PORT='3306'
$env:DB_NAME='ouc_academic'
$env:DB_USERNAME='ouc_app'
$env:FLYWAY_USERNAME='ouc_migrator'
$env:FLYWAY_URL='jdbc:mysql://localhost:3306/ouc_academic?sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true'
$env:FRONTEND_ORIGIN='http://localhost:5173'
$env:SERVER_PORT='8080'
$env:COOKIE_SECURE='false' # 仅localhost HTTP；生产HTTPS必须true
$env:VITE_API_BASE_URL='/api' # 公开变量，绝不放秘密
foreach ($name in @('DB_PASSWORD','FLYWAY_PASSWORD')) {
    $secret=Read-Host "输入 $name" -AsSecureString
    $ptr=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
    try { [Environment]::SetEnvironmentVariable($name,[Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr),'Process') }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
}
# 每环境首次生成一次；安全保存并在以后加载同一值，不能每次启动换密钥
$keyBytes=New-Object byte[] 32
$rng=[Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($keyBytes); $env:APP_ENCRYPTION_KEY=[Convert]::ToBase64String($keyBytes) }
finally { $rng.Dispose(); [Array]::Clear($keyBytes,0,$keyBytes.Length) }
```

生产应使用sslMode=VERIFY_IDENTITY并配置可信CA；REQUIRED只加密不验证身份。测试脚本仅在回环独立实例使用DISABLED/allowPublicKeyRetrieval，不能复制到生产URL。

```powershell
Set-Location backend
.\mvnw.cmd --version
.\mvnw.cmd --batch-mode flyway:migrate
.\mvnw.cmd --batch-mode flyway:info flyway:validate
Set-Location ..
```

预期V1/V2为Success，十张业务表+历史表，sys_role三行，无应用账号。然后在MySQL终端执行`SOURCE database/runtime-grants.sql;`、`SHOW GRANTS FOR 'ouc_app'@'localhost';`确认无DDL、无角色安全字段写入、无审计改删。角色仅SELECT与UPDATE(description)，后者为MySQL行锁所需最窄列级授权，不设角色描述编辑API。应用只用ouc_app，未来启动禁用自动迁移。MySQL DDL可能部分提交；失败保存证据后前向修复，不盲目clean/repair或修改已交付旧迁移。

## 当前可执行：视觉预览和测试

需要Python（本轮3.12）。把python换为本机实际可执行路径：

```powershell
python -m venv .local\venv
.local\venv\Scripts\python.exe -m pip install playwright==1.58.0
.local\venv\Scripts\python.exe -m playwright install chromium
.local\venv\Scripts\python.exe .agents\skills\webapp-testing\scripts\with_server.py --help
# 先进入原前端目录执行npm.cmd run build，随后回到根目录运行浏览器检查
.local\venv\Scripts\python.exe scripts\run-preview-tests.py
.local\venv\Scripts\python.exe scripts\check-project.py
```

自动起18731预览及18732已构建React静态服务，等待networkidle，操作真实DOM、截图后关闭。上游helper的Windows子进程问题及包装器见D14。[截图目录](docs/screenshots/phase1/)只证明预览/工程占位，不是业务验收。手动预览：运行`.local\venv\Scripts\python.exe -m http.server 18731 --bind 127.0.0.1 --directory docs`访问http://127.0.0.1:18731/design-preview.html，完成后Ctrl+C。缓存/工具/构建产物不提交。

## 后端、前端启动和管理员初始化：尚未实现

后端尚无Application.java、application.yml或HTTP服务，不能运行spring-boot:run冒充已完成。阶段2将固定Boot版本、实现环境变量配置和一次性隐藏输入CLI；在不存在任何ADMIN账号时创建，首次登录必须改密+TOTP完成后才能访问业务。当前无可执行CLI，禁止用硬编码SQL账号替代。计划后端端口8080。

前端保留在原目录ouc-academic-system/，原改动文件已备份在.local/original-frontend。进入该目录逐条运行`npm.cmd ci`、`npm.cmd run build`、`npm.cmd run lint`；本轮已修复无行为Button引用与render写ref，最终构建/lint通过。可运行`npm.cmd run dev -- --host localhost`在5173查看中文工程占位页，但完整业务和/api代理尚未实现，不能把占位页监听当业务验收。

计划操作流程：管理者登录改密/绑定TOTP→档案、班级、课程、教师分配→选课和成绩录入/清空；教师登录→我的班级→学生和成绩查询；学生登录→本人资料/班级教师/课程成绩；多角色用顶部切换已授权角色。这些流程当前尚不能操作。API清单、请求/响应、错误码见PROJECT_SPEC，全部标记计划。

## 测试状态、目录与常见问题

数据库和预览命令如上。真实后端单元/HTTP权限集成、密码/TOTP/AES/CSRF/CORS/限流、完整React、三角色真实业务浏览器、新机器全流程均未运行。实际计数、失败与修复见PHASE1_REVIEW，不把SQL协议测试当作Service已实现。

```text
AGENTS.md / README.md / .env.example / .gitignore / skills-lock.json
.agents/skills/                          四技能及规则、示例、许可证
ouc-academic-system/                     保留的用户React模板
backend/pom.xml / mvnw / mvnw.cmd / .mvn/ 数据库验证与固定Wrapper
backend/src/main/resources/db/migration/ V1/V2唯一建表来源
backend/src/test/java/com/ouc/academic/   MySQL测试与参考并发协议
database/                               建库身份准备、迁移后授权
docs/                                   设计、决策、报告、ER、预览、真实预览截图
scripts/                                隔离MySQL、浏览器、文档一致性检查
.local/                                 忽略的工具/实例/日志，禁止提交
```

| 问题 | 处理 |
|---|---|
| npm/npx.ps1禁止运行 | 使用.cmd；不用全局Unrestricted |
| Java/mysql找不到 | 检查安装和PATH，MySQL可用完整bin路径 |
| JDBC连接失败 | 核对版本、实例端口、用户host、隐藏输入密码和TLS；不要在报告贴秘密 |
| 13391/18731/18732占用 | 测试应失败，核对占用而不结束其他任务进程 |
| 8080/5173无业务服务 | 本轮未实现，不能误判为CORS |
| Cookie/CSRF问题（后续） | 统一localhost、credentials include、先取csrf、认证变化后重取，不能关闭CSRF |
| CORS错误（后续） | 精确FRONTEND_ORIGIN/代理和预检，禁止*与credentials |
| Flyway失败 | 查info、历史及实际结构，保留证据；不要盲目repair/clean |
| Wrapper下载失败 | 检查网络/代理与固定版本，保留日志后重试；PS5.1 Target判空已修 |
| 旧模板缺Button/refs lint | 本轮已修复并复验，原文件可在.local/original-frontend找到；业务页面仍待开发 |
| 依赖安装失败 | 检查真实版本/网络，保留锁文件，不强制升级latest |

安全提醒：禁止提交.env、真实个人数据、密码/哈希/TOTP/密钥、浏览器Cookie、数据目录/备份/日志、教材/课件/作业原件。公开仓库所有提交按全网可见。阶段0/1开发完成后，用户已授权将本版本提交并发布到main；发布记录见阶段报告第10节，功能实现范围保持不变。
