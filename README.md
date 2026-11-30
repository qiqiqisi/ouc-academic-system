# OUC 教务管理系统

数据库系统课程背景下的**非官方教学演示项目**，不是中国海洋大学官方教务系统，不代表学校立场。教务业务、关系模式及技术栈均为项目设计决策，不能说成教师指定要求；仅使用合成数据。

## 数据库课程实验报告

[阅读 PDF](report/ouc-academic-system-report.pdf) · [查看 LaTeX 源码和编译方式](report/README.md)

## 在 Windows 上运行

在 PowerShell 输入：

```powershell
Set-Location 'D:\ouc-academic-system'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1
```

终端出现 `Open http://localhost:5173` 后，打开 [教务管理系统](http://localhost:5173)。首次运行会让你输入自定的管理者账号和至少 16 位的临时密码。网页首次登录后修改密码，再用验证器应用扫码并输入动态验证码。绑定后请保留该验证器。以后启动使用同一条命令和已设置的密码。

需要 JDK 19、Node.js 22.20+ 和 MySQL Community Server 9.1.0 二进制。首次构建需要访问 Maven Central，以及在未安装前端依赖时访问 npm registry。脚本默认使用 MySQL 安装目录 `C:\Program Files\MySQL\MySQL Server 9.1`，可用 `-MySqlHome` 指定另一目录。脚本仅在回环地址运行自己的 MySQL（13392）、后端（8080）和 Vite（5173），数据及受当前 Windows 用户保护的凭据保存在 `.local/app-local`。关闭时按 `Ctrl+C`。

可在 PowerShell 检查本机版本：

```powershell
java -version
node --version
npm.cmd --version
git --version
& 'C:\Program Files\MySQL\MySQL Server 9.1\bin\mysqld.exe' --version
```

| 身份 | 操作路径 |
|---|---|
| 管理者开课 | 「学院管理」新增学院 → 「班级管理」选择学院 → 建教师、学生和课程 → 「学期管理」建学期 → 「学期开课」新开教学班，选择课程、老师，填写每周时间与地点 |
| 从教师档案开课 | 「教师管理」找到教师 →「开课与授课安排」→「新开教学班」，任课教师已带入 |
| 教师审核、录分 | 「我的授课课程」在对应教学班点击「审核选课」同意或拒绝，点击「录入成绩」查看已获同意的学生并录分。在「我的课表」按学期查看本人授课安排 |
| 学生选课与成绩 | 「申请选课」选择学期 → 提交 →「我的选课申请」查进度或撤回待处理申请 →「我的课表」按学期查上课时间及地点 →「我的课程与成绩」查看加权平均分和班内排名 |
| 资料与照片 | 学生或教师在「我的资料」发起修改。管理者在「资料审核」处理。籍贯、获奖经历、照片平时可留空 |
| 通告与评奖 | 管理者用「通告栏」发布或隐藏选课通知、校运会等内容，用「评奖评优」设置开放窗口并审核申报。学生申报奖学金或助学金前须补齐籍贯与获奖经历并获审核通过 |

正式学期按北京时间显示选课及评奖窗口。学生待审申请会占用上课时段，撤回可释放。关闭选课只停止提交，已提交的申请仍可审核。审批同意后可在课表中查看。学分加权平均按已录入课程计算，空分跳过，零分计入。

原本地账号和密码状态由数据库保留。新增账号时由管理者输入临时密码，账号首次登录时须改密。升级原数据库前先停止应用并备份。V4–V6 保留原账号、授课关系、正式选课、成绩和申请，旧业务归入「历史学期（原系统）」。原全局窗口留档，新的学期窗口从关闭状态开始。课程可关联多个学院，历史课程的初始归属来自既有任课教师，无授课证据时由管理者重新分配。

### 启动带历史数据的独立演示库

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -Demo
```

首次运行分别输入演示管理者的账号与临时密码，再为演示学生和教师自选临时密码。之后使用同一命令启动。数据库保存在 `.local/app-demo`。此库包含三个连续学期、三个学院、六位教师、十八位学生、历年成绩、待审选课，以及校运会、选课通知、公示与评奖。可用演示用户名 `demo.teacher01`、`demo.student01` 和你输入的密码登录。两种模式默认占用同一组端口，需要同时打开时使用不同的 `-FrontPort`、`-ApiPort`、`-MySqlPort`。

## 文档和架构

- [规格、角色矩阵、业务 API及目录](docs/PROJECT_SPEC.md)
- [全部字段、主外键、约束、索引、事务、SQL及ER图](docs/DATABASE_DESIGN.md)
- [认证、TOTP、Session、CSRF、CORS、限流和审计](docs/SECURITY_DESIGN.md)
- [设计决策及迁移影响](docs/DECISIONS.md)
- [视觉与React方案](docs/VISUAL_DESIGN.md)、[历史设计预览](docs/design-preview.html)

```mermaid
flowchart LR
    B[React / Vite 浏览器] -->|JSON / Cookie / CSRF| S[Spring Boot / Security]
    S --> J[Service事务 / JdbcTemplate显式SQL]
    J --> M[(MySQL InnoDB)]
    F[独立Flyway迁移身份] --> M
```

Spring Boot 通过 JdbcTemplate 和显式 SQL 管理数据。前端开发服务将同源的 `/api` 请求代理到后端，Flyway 由单独的迁移账号运行。

| 技术 | 基线与当前状态 |
|---|---|
| JDK | 19；本机Oracle Java19+36，非LTS；保留基线，未来建议另立决策升级受维护LTS |
| Node/npm | 要求Node22.20+；实测24.18.0 / 11.16.0 |
| MySQL | 9.1.0，本机该版本二进制；隔离13391端口实测，不改现有MySQL91服务 |
| Flyway/Connector/J | 固定13.12.2 / 9.1.0；旧11.7.2试跑的未验证版本警告促成调整 |
| Maven | Wrapper3.3.4、Maven3.9.11；PS5.1的空Target判定已做最小兼容修正 |
| Spring Boot | 固定 3.5.16，沿用 JDK 19 基线 |
| 前端 | React 19、TypeScript、Vite、Tailwind 构建插件，沿用现有锁文件 |
| Playwright | Python 包 1.58.0，用于真实浏览器业务验收 |

JDK 19 和 MySQL 9.1 的维护范围见验收报告。版本兼容范围见 [Spring Boot 系统要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html)。

## 角色和数据库

管理者拥有全局教务管理权限，教师的读写权限由 `offering_teacher` 限定到教学班，学生只能写入本人申请和读取本人课表、档案、成绩。各角色的身份从当前 Session 推导。

```mermaid
erDiagram
    department ||--o{ academic_class : contains
    academic_class ||--o{ student : contains
    course ||--o{ course_offering : offered_as
    department ||--o{ course_department : owns
    course ||--o{ course_department : listed_under
    academic_term ||--o{ course_offering : opens
    teacher ||--o{ offering_teacher : teaches
    course_offering ||--o{ offering_teacher : assigned
    course_offering ||--o{ teaching_slot : meets
    course_offering ||--o{ section_request : requested
    student ||--o{ section_request : submits
    course_offering ||--o{ section_enrollment : enrolls
    student ||--o{ section_enrollment : studies
```

当前有 20 张业务表。教学班主键是 **offering_id**，`(学期,课程号,教学班号)` 是候选键。选课和成绩以 `(学号,offering_id)` 为主键。学院、班级、课程目录、教学班和老师分别建模。具体外键、列约束、事务锁、历史数据迁移和所有字段见 [数据库设计](docs/DATABASE_DESIGN.md)。

## 手动运行与数据库迁移

日常使用运行顶部的一条命令即可。如果要手动管理独立的 MySQL 环境，先通过本机 DBA 执行 `database/provision.sql`，保存随机生成的数据库密码。若数据库或账号已经存在，先核对现有配置。以下命令在项目根目录执行，数据库在本例使用 3306。

```powershell
$env:DB_URL = 'jdbc:mysql://localhost:3306/ouc_academic?sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true'
$env:DB_USERNAME = 'ouc_app'
$env:FLYWAY_URL = $env:DB_URL
$env:FLYWAY_USERNAME = 'ouc_migrator'
foreach ($name in @('DB_PASSWORD','FLYWAY_PASSWORD','APP_ENCRYPTION_KEY')) {
    $secret = Read-Host "Input $name" -AsSecureString
    $buffer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
    try { [Environment]::SetEnvironmentVariable($name,[Runtime.InteropServices.Marshal]::PtrToStringBSTR($buffer),'Process') }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($buffer); $secret.Dispose() }
}
Set-Location .\backend
.\mvnw.cmd -B flyway:migrate flyway:info flyway:validate
Remove-Item Env:\FLYWAY_PASSWORD
```

`APP_ENCRYPTION_KEY` 每个环境生成一次，使用安全随机 32 字节的 Base64 值，后续启动沿用。使用 Windows PowerShell 的 `RandomNumberGenerator.Create().GetBytes(...)` 或本地密钥管理器生成并保存。正式环境使用可信证书和 `sslMode=VERIFY_IDENTITY`。应用只读进程环境变量，`.env.example` 用于说明字段。

迁移显示 V1–V6 成功后，用 DBA 执行 `database/runtime-grants.sql`。升级现有库也需执行一次，以更新运行账号权限。首次运行在 `backend` 目录创建管理者并启动后端：

```powershell
.\mvnw.cmd -B -DskipTests package
java -jar .\target\academic-system-0.2.0.jar --bootstrap-admin
java -jar .\target\academic-system-0.2.0.jar
```

已有管理者时，直接执行最后一行。另开一个 PowerShell 启动前端：

```powershell
Set-Location 'D:\ouc-academic-system\ouc-academic-system'
npm.cmd ci
npm.cmd run dev -- --host localhost
```

前端默认将 `/api` 代理到 `http://127.0.0.1:8080`。如需单独配置端口，在后端终端设置 `SERVER_PORT` 与 `FRONTEND_ORIGIN`，在前端终端设置 `OUC_LOCAL_API_TARGET`。

## 验证命令

在仓库根目录运行数据库约束测试：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-database.ps1
```

浏览器验收使用不同的端口和新的 MySQL 数据目录。首次需要安装测试环境：

```powershell
py -3 -m venv .local\venv
.\.local\venv\Scripts\python.exe -m pip install playwright==1.58.0
.\.local\venv\Scripts\python.exe -m playwright install chromium
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -Verify -FrontPort 15174 -ApiPort 18181 -MySqlPort 13393
```

前端静态检查：

```powershell
Set-Location .\ouc-academic-system
npm.cmd run build
npm.cmd run lint
```

## 排查运行问题

| 现象 | 处理 |
|---|---|
| 打开 18731 看到预览 | 18731 是历史设计页，从仓库根目录运行 `scripts/run-local.ps1`，访问终端显示的地址 |
| 提示连接不上教务服务 | 确认启动脚本已显示浏览器地址，检查 `.local/app-local/backend.stdout.log` 和 `backend.stderr.log` |
| MySQL 二进制找不到 | 用 `-MySqlHome '安装目录'` 指定 MySQL 9.1 的上级安装目录 |
| 端口已占用 | 用 `-FrontPort`、`-ApiPort` 或 `-MySqlPort` 指定空闲端口 |
| 动态验证码无效 | 检查系统与验证器的时间，等待新验证码出现，再输入 |
| 初始化反复失败 | 保留 `.local/app-local` 内的日志和数据，查看迁移错误或联系维护者 |
| npm PowerShell 执行策略报错 | 使用 `npm.cmd` |

课表按学期固定的每周时段展示。请在接收申请前核对任课教师和地点，已有申请历史的教学班会锁定开课信息。正式选课后的退课由管理者处理。部署边界及验收证据见 [实现与验收报告](docs/IMPLEMENTATION_REVIEW.md)。
