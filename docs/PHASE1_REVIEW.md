# 阶段 0/1 审查与验证报告

后续的正式业务应用和运行结果见 [2026-11-20 实现与验收报告](IMPLEMENTATION_REVIEW.md)。本文以下内容保留阶段 0/1 历史快照。

日期：2026-11-15。**设计文档、目标MySQL迁移和验证已完成；完整教务业务未实现。** 当前状态为阶段0/1 PASS（限本文范围），业务系统 NOT_IMPLEMENTED，不是最终项目交付PASS。全部产品安排为项目设计决策，不编造教师要求。

## 1. 仓库、原件与阅读范围

工作目录核实为D:\ouc-academic-system。开始时本地HEAD为91d23b1a803bf518e8eef795def53307ed949430，仅README已被Git跟踪，规范、技能、skills-lock和嵌套React目录均已有未提交文件。检查了全部源文件路径、配置与技能清单，排除node_modules等安装产物。阶段0/1开发期间未reset/clean/merge、不覆盖锁文件，仅本地交付；用户后续授权发布的范围见第10节。

通过GitHub连接器读取仓库元数据、完整远端树和main分支：Public，main最新读取为94515d4e10b274ca200a309c4c8107ccb8c095f6，远端文件为AGENTS.md与README.md。本地origin/main引用未fetch，不能用本地“同步”提示断言远端一致。远端AGENTS blob bd2521721913998060ebb2b184733a46b1614a16与本地修改前git hash-object相同。原AGENTS已备份到忽略目录.local/AGENTS-before-phase1.md；涉及的四个前端原文件备份到.local/original-frontend。

实际读取：

- 完整原AGENTS.md（1,473行，分段读取覆盖首尾，未只读用户截断消息）；原根README、skills-lock.json。
- 四个SKILL.md；React规则async-parallel、bundle-conditional、rerender-derived-state-no-effect、client-swr-dedup；技能目录全部路径清单和来源锁。
- 原前端package.json、锁文件版本结构、README、components.json、index.html、main.tsx、App.tsx、index.css、theme-provider.tsx、AnimatedContent.tsx、lib/utils.ts、三个tsconfig、vite.config、eslint.config、prettier配置、子目录.gitignore。
- 官方Maven Wrapper相关脚本与properties；webapp-testing helper先运行--help，实际使用并遇Windows进程问题后才读取源码诊断。
- 所有本轮新增文档、SQL、测试与脚本的内容一致性复核；小SVG静态素材和技能规则全集仅纳入路径/文本扫描，没有声称逐行精读70份规则或依赖源码。

原README具有官方身份歧义，已改为非官方课程演示声明。没有复制课程原件、真实个人信息或任何真实凭据。公开源扫描未发现已知令牌/私钥/真实秘密；自动扫描不是绝对无秘密证明，.local与测试XML不公开。

## 2. 技能安装和实际参与

先执行node -v、npm -v；node24.18.0，npm.ps1被策略拦截，改npm.cmd得11.16.0。受限npx请求未完成，获工具权限后在根目录实际运行四条指定skills add命令，再skills list和目录/锁检查，四技能均列为项目级Codex技能。来源及哈希见skills-lock.json，不以“目录本来存在”冒称本轮安装。新会话可发现，本轮已通过读取并应用指令使用。

| 技能 | 具体工作 | 产物/证据 |
|---|---|---|
| frontend-design | 两遍设计计划：六色、中文字体、四角色布局，去掉图片/装饰海浪/同质统计卡 | VISUAL_DESIGN及独立HTML；无校徽 |
| vercel-react-best-practices | 统一api/auth方案、身份后独立请求并行、角色页lazy、派生状态不复制、拒绝机械套用Next规则；修复render写ref | 规格/视觉文档、模板build/lint |
| web-design-guidelines | 获取最新官方command.md，检查语言、焦点、表单、只读语义、URL状态、reduced-motion等，修复预览和模板基础问题 | 下节file:line审查与16项浏览器检查 |
| webapp-testing | Python Playwright启动Chromium、networkidle后查DOM，操作/截图 | 独立预览16项、真实React工程占位7项；9张截图及两JSON，非业务验收 |

额外读取skill-installer指导来源核查；安装方式按用户明确的项目级npx命令执行，不改用全局安装。

## 3. 14项问题、修复与决策变化

详情及每项原方案、风险、修改、优缺点、迁移/验证见[DECISIONS](DECISIONS.md)。

| ID | 主要问题 | 当前处理 |
|---|---|---|
| D01 | 两表UNIQUE和无锁查重不能跨表互斥 | CHECK判别列+复合FK数据库实测、并发双绑拒绝；Service角色一致性待实现 |
| D02 | 先修链并发成环 | 稳定ADMIN行锚+当前读协议，双连接/多步环测试；列级授权例外已实测 |
| D03 | TOTP无防重放状态 | 增last_used_step与状态CHECK/原子消费参考测试；算法待实现 |
| D04 | 会话撤销、全部角色混入权限 | 增auth_version，明确active_role单值与事务复核，HTTP实现待阶段2 |
| D05 | 首次改密/MFA、多角色绕行/并发引导 | 状态机与锁序修订，保护最后管理者；CLI/MFA待实现 |
| D06 | SPA CSRF/CORS/Session只写口号 | 补csrf API、刷新流程与同源部署契约；HTTP测试未运行 |
| D07 | 角色、绑定、教师分配有功能无API | 补完整计划契约，未开放接口 |
| D08 | 用户名/年份/空值/小数不明确 | DDL规范值、范围/非空CHECK及测试，API小数校验待实现 |
| D09 | 失败审计回滚、运行权限过宽/不足 | 失败独立事务方案，运行授权脚本和真实低权限正反例通过 |
| D10 | 限流无阈值/资源界限 | 明确阈值、内存上限/CPU限额，负载测试待实现 |
| D11 | 依赖兼容未证明 | 固定Flyway13.12.2+Connector9.1+Java19+MySQL9.1实测；Boot候选未测 |
| D12 | 模板缺Button、render写ref | 原件备份后最小修复，移除无行为按钮引用；最终build/lint通过 |
| D13 | lang/en、英文占位、隐形单键/Storage错误 | 中文占位、默认关闭快捷键、存储异常容错、color-scheme修复；预览审查 |
| D14 | 根忽略/README/复跑工具不足 | 完整README、忽略、无效示例、Wrapper兼容修复、Windows浏览器服务包装器 |

数据库仍为十业务表，没有删除用户数据；初始未发布模式增加3个profile_kind字段和2个认证状态字段。新建V1/V2已验证；若迁往已有数据环境，必须审计双绑与回填、增加后续迁移，不直接覆盖已执行V1。运行账号额外只有sys_role.description列级UPDATE用于锁，不能声称整张角色表绝对只读。

## 4. 最终数据库与ER

十表：student、course、sc、academic_class、teacher、teacher_class、sys_account、sys_role、sys_account_role、sys_audit_log。所有字段、类型、PK、候选键、UNIQUE、CHECK、11条FK、二级索引、RESTRICT/SET NULL与Service边界见[DATABASE_DESIGN](DATABASE_DESIGN.md)。含字段的完整ER源为[er.mmd](er.mmd)，文档与README内嵌Mermaid关系图。Flyway另有history表，共11张物理表。

不把SQL测试当HTTP权限证明；角色与档案一致性、多步防环、最后管理员、MFA都需要Service实现。JdbcTemplate保留显式SQL、参数绑定和Service事务；Spring Security承担认证与请求层防护，行级权限必须自己实施。

## 5. 文件与目录

实际新增的项目交付文件（不含已有技能重装、.local工具/缓存/日志/备份、target/dist）：

```text
.gitignore
.env.example
backend/pom.xml
backend/mvnw
backend/mvnw.cmd
backend/.mvn/wrapper/maven-wrapper.properties
backend/src/main/resources/db/migration/V1__create_core_tables.sql
backend/src/main/resources/db/migration/V2__seed_roles.sql
backend/src/test/java/com/ouc/academic/DatabaseMigrationTest.java
database/provision.sql
database/runtime-grants.sql
docs/PROJECT_SPEC.md
docs/DATABASE_DESIGN.md
docs/SECURITY_DESIGN.md
docs/DECISIONS.md
docs/VISUAL_DESIGN.md
docs/PHASE1_REVIEW.md
docs/er.mmd
docs/design-preview.html
docs/screenshots/phase1/login.png
docs/screenshots/phase1/admin.png
docs/screenshots/phase1/teacher.png
docs/screenshots/phase1/student.png
docs/screenshots/phase1/login-mobile.png
docs/screenshots/phase1/admin-mobile.png
docs/screenshots/phase1/teacher-mobile.png
docs/screenshots/phase1/student-mobile.png
docs/screenshots/phase1/browser-results.json
docs/screenshots/phase1/react-shell.png
docs/screenshots/phase1/react-shell-results.json
scripts/test-database.ps1
scripts/test-design-preview.py
scripts/test-react-shell.py
scripts/run-preview-tests.py
scripts/check-project.py
```

实际修改：README.md、AGENTS.md；原前端index.html、src/App.tsx、src/components/AnimatedContent.tsx、src/components/theme-provider.tsx。未改package.json/package-lock、不搬嵌套工程；临时补建Button后确认无行为占位不需按钮，最终移除该新文件，没有遗留无用Button源码。

现有前端仍ouc-academic-system/，只有工程占位；后端只有验证pom/Wrapper/SQL/tests，无Application/生产Controller。目标约20–25个Java业务文件和约12–18个前端主要文件的职责清单见PROJECT_SPEC“技术组织与目录”，不能把规划树当已生成源文件。

## 6. 实际命令及最终结果

| 命令/检查 | 最终状态 | 证据范围 |
|---|---|---|
| 四条npx.cmd skills add、skills list | PASS，4技能 | 来源/目录/锁确认 |
| powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\test-database.ps1 | PASS：92 tests，0 failure/error/skipped | MySQL9.1.0+Java19+Connector9.1+Flyway13.12.2 |
| Wrapper flyway:info、validate、migrate | PASS | V1/V2 Success，重复迁移0 |
| provision.sql→低权限迁移→runtime-grants.sql | PASS，计入92项中的1项场景 | 真实随机数据库凭据仅内存；允许业务、拒绝角色安全字段/审计改删/DDL/历史表读取 |
| .local\venv\Scripts\python.exe scripts\run-preview-tests.py | PASS：预览16项+React工程占位7项 | Chromium145.0.7632.6，9截图；真实业务未实现 |
| npm.cmd run build（原前端目录） | PASS | tsc -b及Vite8.3.8构建，非业务验收 |
| npm.cmd run lint（原前端目录） | PASS | 原refs错误已修，无规则降级 |
| scripts/check-project.py | PASS：16检查 | 字段/ER/链接/版本/11FK；6项对比度均通过门槛 |
| git diff --check、忽略与敏感模式扫描 | PASS，120份文本无已知秘密模式命中 | .env/.local/target/dist/node_modules被忽略，.env.example可交付；非绝对安全认证，阶段开发结束时未push |

最终MySQL运行目录.local/mysql-20261115_225849_429，测试耗时2.408秒（仅JUnit，不含建库/启动/下载），结束已关闭；现有MySQL91服务保持Running。原始surefire XML不公开以免环境变量泄漏；报告只摘录计数，不给出真实密码或哈希。92项包括新增“最后ACTIVE管理员并发不能归零”的参考协议场景；该场景仍不是HTTP实现验收。

预览16项：中文DOM、跳转正文与焦点、空表单错误定位、三页面切换与截图、无结果/重置、URL重载恢复、浏览器返回、reduced-motion、四页面390px无整页溢出、无JS pageerror。检查非屏幕阅读器实测，也未测所有浏览器；完整业务验收另做。

真实React工程占位另7项：构建产物执行并显示、中文文档语言、非官方与未完成声明、默认关闭单键快捷键、390px无整页溢出、模拟Storage访问抛异常仍渲染、无JS pageerror。对比度实算：主蓝/白7.38、正文/白12.91、辅助文/白6.23、错误/白6.57、输入边界/白6.23、焦点/雾白6.85。

## 7. 失败、修复和未运行（保留证据边界）

- npm -v首次被npm.ps1策略拦截，npm.cmd成功；未更改全局执行策略。CIM服务查询受限，改查实际二进制版本及Get-Service；不猜数据库服务密码。
- Maven首次-D参数被PS拆开，生成命令失败；参数加引号后成功。官方Wrapper3.3.4在PS5.1对空Target[0]报错，最小判空修复后成功；固定分发SHA256。
- Flyway11.7.2首轮75通过但警告MySQL版本未验证；换官方13.12.2后90项通过，再加入低权限场景得到91项。
- 新低权限场景先出现1 ERROR：sys_role SELECT不足以FOR UPDATE；增加仅description列级UPDATE后锁成功。随后的1 FAILURE是预期1142与实际列权限拒绝1143不同，调整为精确1143并保留拒绝断言，91通过；再补最后管理员并发场景最终92通过。没有授予整表角色写或删除断言。
- 原前端build因缺Button失败；lint因render写ref失败。备份后修复并复验，没有通过降级规则处理。
- 上游with_server首次14项通过，但Windows shell=True只停shell导致孤儿，后续ERR_EMPTY_RESPONSE；排查命令与工作目录后仅清理本任务进程，改用自有包装器最终16项通过并确认端口无监听。没有修改技能原件或结束其他项目进程。
- 文档一致性初版脚本将FK误计13（实际11）而失败，修正计数；未完成报告链接也曾被脚本正确检出，完成报告后复验。未把中途失败伪装成通过。

NOT_RUN/NOT_IMPLEMENTED：Spring Boot启动与完整组合、管理员引导、登录/首次改密/TOTP/AES、Session撤销、CSRF/CORS/限流、HTTP IDOR/权限矩阵、CRUD/成绩/审计API、真实业务浏览器、新机器端到端安装、压力/恢复/备份演练、屏幕阅读器和Firefox/WebKit。没有提供真实登录/管理者总览/真实选课等业务截图冒充验收。

## 8. web-design-guidelines 文件审查

下列为原件发现及本轮处理，行号指原件/对应文件，原件有本地备份：

```text
ouc-academic-system/index.html:2 - lang=en与中文产品不符 → 已改zh-CN
ouc-academic-system/index.html:7 - vite-app标题 → 已改中文占位标题
ouc-academic-system/src/App.tsx:8 - 英文模板/无行为Button → 已改中文非官方占位并移除无行为控件
ouc-academic-system/src/components/theme-provider.tsx:87 - Storage访问异常可能阻止页面 → 已补容错
ouc-academic-system/src/components/theme-provider.tsx:134 - 未公开的单键换肤 → 默认关闭
ouc-academic-system/src/components/AnimatedContent.tsx:89 - render写ref被React lint拒绝 → 布局Effect更新
docs/design-preview.html:1 - 已复核中文语义、label、焦点、键盘、表格、URL状态、reduced-motion；预览范围PASS
```

界面规范与项目中文要求冲突时以项目简体中文为准，不照搬英文Title Case等规则。不为小型分页表机械引入虚拟列表。对比度由check-project计算，人工截图复核宽/窄布局，仍不宣称完整WCAG认证。

## 9. 后续开发与限制

阶段2先固定Boot版本并实现数据源/独立迁移、统一DTO/错误、账号登录状态机、隐藏输入管理员CLI、MFA防重放、auth_version、CSRF/CORS/限流和拒绝权限测试。阶段3将本轮参考锁协议迁入Service，完成角色/绑定/最后管理员并发测试，再开发管理CRUD与教师学生只读API。阶段4实现真正的蓝白React页面；阶段5对业务跑界面审查及真实浏览器验收。

主要代价：复合类型键增加冗余字段/索引；ADMIN元数据行兼任写锁锚且description有最窄写授权；课程写串行；旧Java/MySQL基线维护风险；十表不表达学期、重修、多先修。上述限制已记录，没有擅自扩大产品范围，也不能以迁移通过断言系统安全或项目全部完成。

## 核验用官方来源

- [Spring Boot3.5系统要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html)：文档Java17–25范围包括19，Boot本机未运行。
- [Flyway13.12.2固定版本pom](https://github.com/flyway/flyway/blob/flyway-13.12.2/pom.xml)：Java release17。
- [同版本MySQLDatabase源码](https://github.com/flyway/flyway/blob/flyway-13.12.2/flyway-database/flyway-mysql/src/main/java/org/flywaydb/database/mysql/MySQLDatabase.java)：升级提示界限9.4；9.1实际本机另测。
- [Spring Security CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)：Session token/SPA更新行为；不声称配置已经实现。
- [最新Web Interface Guidelines](https://raw.githubusercontent.com/vercel-labs/web-interface-guidelines/main/command.md)：本轮获取并应用；英文文案规则按中文项目约束调整。

## 10. 用户授权后的版本发布

用户明确要求将本版本提交并push到GitHub，目标main。发布前fetch确认远端比本地多94515d4的规范提交（仅增加原始AGENTS.md），发布保留此历史，采用普通合并与push，不强推。

发布内容为根规范/README、五份设计与审查/视觉材料、数据库迁移与验证工程、既有React工程、四项技能及来源锁、脚本和9张真实预览/占位截图。继续排除.env、.local工具/数据库/原件备份、node_modules、target、dist、原始测试XML/日志。复核不改变任何业务功能或数据库模式；测试结果仍只覆盖阶段0/1。

发布前复跑目标MySQL92项、React build/lint、浏览器预览16项与工程占位7项、文档一致性16项；提交前检查暂存文件名/内容和敏感模式。最终提交、远端main及完整文件树是否相符，以Git提交历史与发布后的远端核验为准。

发布暂存范围143个文件（含9个PNG），总约1.25MB；134份文本未命中已知令牌/私钥模式，快照与Git暂存内容在换行规范化后逐文件一致。全量git diff --cached --check仅在第三方.agents技能原文发现144处空白格式提示，项目自身文件无该类问题；保留上游技能原文与来源哈希，不把全量检查写成零提示。原始日志/数据库/工具目录均未暂存。
