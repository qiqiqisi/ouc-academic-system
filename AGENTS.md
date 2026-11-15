# AGENTS.md — OUC 教务管理系统

> 本文件是整个仓库的项目级开发规范与需求基线。所有编码代理（包括 Codex）在开始任何任务前，必须先完整阅读本文件。若本文件与用户在当前对话中明确提出的新要求冲突，以用户最新、明确的要求为准；完成变更后必须同步更新本文档和相关设计文档。

---

## 0. 项目级总原则

### 0.1 项目身份

- 项目名称：OUC 教务管理系统（OUC Academic System）。
- GitHub 仓库：qiqiqisi/ouc-academic-system。
- 项目定位：数据库系统课程背景下的自定义教学演示项目，不是中国海洋大学官方教务系统，也不代表学校官方立场。
- 所有面向用户的界面文案使用简体中文；产品名称 OUC 可保留英文。
- 项目目标不是单纯做一个后台网页，而是实现一个可以运行、可以验证、能体现关系数据库设计与 SQL 能力的完整小型系统。

### 0.2 对需求的理解

必须区分以下两类内容：

1. **课程材料明确给出的知识点和作业要求**：只能按原材料表述，不得擅自改写成老师的项目要求。
2. **本项目自行确定的产品和工程方案**：例如教务管理业务、三种用户角色、10 张关系表、技术栈、页面功能、安全策略。这些是项目设计决策，不得声称是老师直接要求的。

课程材料没有明确要求必须开发“教务管理系统”，也没有明确要求必须采用本文件列出的技术栈、角色、10 张表或视觉设计。它们是本项目的设计范围。

### 0.3 允许修正问题，但禁止静默变更

用户授权 Codex 在发现设计、数据库、代码、安全、兼容性或文档问题时主动修复，不要求只报告问题。

发现问题后必须按以下流程执行：

1. 说明问题是什么、出现在哪里、为什么是问题。
2. 判断问题属于数据正确性、安全性、功能缺陷、可维护性、兼容性还是体验问题。
3. 在不破坏既有数据、不扩大无关范围的前提下，直接修复能够安全修复的问题。
4. 对数据库模式、权限规则、API 契约、技术栈等重要决策的调整，必须写入 docs/DECISIONS.md，记录原方案、问题、修改方案、理由、优缺点、影响范围和验证结果。
5. 同步更新 README.md、数据库设计文档、测试和本文件中受影响的内容。
6. 不得只在最终回复中说“已经修复”，必须实际修改文件并运行可执行的验证。
7. 如果问题无法安全解决，或会导致数据丢失、核心产品范围变化、不可逆迁移，先保留现场、写清楚风险和备选方案，再向用户说明；不得擅自删除数据或伪造完成状态。

对于一般工程问题，优先采用最小、稳妥、可解释的修复，不要每遇到问题就引入新的框架、服务或数据库表。

### 0.4 真实性与安全底线

- 不得编造测试结果、运行结果、性能数据、截图或部署状态。
- 未实际执行的测试必须标记为“未运行”，不能写成“通过”。
- 不得把示例账号、默认密码、密钥、令牌、真实个人信息写入 Git。
- 本仓库当前为 **Public 公开仓库**。所有提交都应按全网可见处理。
- 只使用合成的演示数据，不使用真实学生、教师或其他个人的姓名、学号、联系方式、成绩、账号资料。
- 不要把课程教材 PDF、完整课件、作业原件或其他有版权/隐私风险的材料复制进仓库。
- 不要提交 .env、数据库备份、真实 SQL dump、日志中的个人信息、浏览器 Cookie、SSH 私钥、GitHub Token、API Key 或任何认证凭据。
- 如果发现仓库中已经存在疑似敏感信息，立即停止继续传播；不要把内容复制到回复或新文件中，先告知用户并建议撤销/轮换凭据。

---

## 1. 产品目标、用户和功能边界

### 1.1 核心目标

实现一个前后端分离的教务管理系统，使用 MySQL 保存真实关系数据，通过 Java 后端执行 SQL、事务和权限判断，React 前端提供管理者、教师、学生三种使用模式。

项目必须体现：

- 关系模式、实体和实体之间的联系。
- 主键、候选键、唯一约束、外键和参照完整性。
- 实体完整性、参照完整性、用户定义完整性。
- 一对多、多对多、自关联关系。
- SQL 的查询、插入、删除、更新、连接、分组统计和事务。
- 关系代数中的选择、投影、连接、集合运算等思想。
- 数据库安全性与应用层访问控制。
- 数据库模式与用户视图的分层思想。
- 可复现的数据库初始化、迁移、运行和测试流程。

### 1.2 三种角色

系统只定义三种基础角色：

- ADMIN：管理者。
- TEACHER：教师。
- STUDENT：学生。

角色标识建议使用稳定代码 ADMIN、TEACHER、STUDENT；界面显示名称使用“管理者”“教师”“学生”。

角色与权限必须由后端确定。前端隐藏菜单或按钮不构成权限控制。

### 1.3 功能范围

#### 公共功能

- 登录、退出登录。
- 查询当前账号信息和当前可用角色。
- 修改本人密码。
- 初次登录修改临时密码。
- 如果账号拥有多个角色，可以在已授权角色之间切换。
- 查看清晰的加载、空数据、成功和失败状态。
- 不提供公开注册入口。

#### 管理者模式

管理者拥有全局教务数据管理权限：

- 数据总览：学生、教师、班级、课程、选课记录等统计。
- 学生管理：新增、查询、修改、删除（删除必须满足外键约束）。
- 教师管理：新增、查询、修改、删除（删除必须满足外键约束）。
- 班级管理：新增、查询、修改、删除。
- 课程管理：新增、查询、修改、删除；维护先修课程关系。
- 选课管理：为学生创建或移除选课记录。
- 成绩管理：录入、修改、清空成绩；成绩允许暂时为空。
- 账号管理：创建账号、绑定学生/教师档案、分配角色、停用/启用账号、重置密码。
- 安全审计：查询重要操作日志。
- 不允许通过前端绕过后端权限检查。

#### 教师模式

教师第一版为只读模式：

- 查看本人教师资料。
- 查看本人负责的班级。
- 查看负责班级中的学生。
- 查看负责班级学生的选课和成绩。
- 只能访问 Teacher_Class 中与本人 TeacherID 关联的班级。
- 不允许查看其他教师未分配班级的数据。
- 第一版不允许教师修改学生资料、选课或成绩。

#### 学生模式

学生第一版为只读模式：

- 查看本人学生资料。
- 查看本人所在班级。
- 查看本人班级的教师。
- 查看本人课程和成绩。
- 只能查看本人 Student 记录、本人 SC 记录以及为展示这些信息所必需的课程/班级/教师信息。
- 不允许通过修改 URL、请求参数、学号或请求体查看其他学生的个人资料、成绩或选课记录。
- 第一版不提供学生自主选课、退课、修改成绩或公开查看全班学生名单的功能。

### 1.4 多角色规则

- 一个账号可以拥有多个角色，例如 ADMIN + TEACHER，或者 ADMIN + STUDENT。
- 同一个账号不得同时绑定 Student 和 Teacher 两种业务档案。
- 纯管理者账号可以不绑定 Student 或 Teacher 档案。
- 如果账号具有多个角色，前端只能展示后端返回的可用角色。
- 角色切换必须调用后端接口；后端必须检查该账号确实拥有目标角色，并在服务端会话中更新当前角色。
- 每个受保护请求都必须在后端重新验证当前身份和数据范围。
- 不能把前端传来的 role、sno、teacher_id、class_id 直接当作授权依据。

**重要实现约束（D01，2026-11-15修订）：** 两个独立 UNIQUE 不能保证跨表互斥。当前模式在 sys_account 增加 profile_kind，在 student/teacher 增加 CHECK 固定类型列，通过 (account_id,profile_kind) 复合外键引用账号同名 UNIQUE 键，数据库阻止双绑。Service 仍须先锁定共同账号行 FOR UPDATE，在同一事务中更新档案、角色、类型与审计；STUDENT/TEACHER角色必须有真实同类档案，类型标记本身不能授权。数据库及并发测试见 backend/src/test，权衡见 docs/DECISIONS.md。

### 1.5 第一版明确不做的内容

除非用户后续明确要求，不增加以下范围：

- 微服务、服务网格、分布式部署。
- Redis、消息队列、复杂缓存系统。
- 复杂工作流、审批系统。
- 排课、教室、课表、考勤、学费、毕业审核。
- 即时通讯、论坛、社交功能。
- 学生自主选课和教师自主改分。
- 移动 App、小程序或多端同步。
- 第三方 OAuth 登录。
- 真实学校生产数据接入。
- 复杂的可配置权限表达式或独立权限规则表。

如果确有必要增加范围，先判断是否能通过现有 10 张表和简单业务逻辑完成；必须说明收益、复杂度和维护成本。

---

## 2. 课程材料与作业依据

以下是已提供材料中可以确认的内容。它们是课程知识背景和作业依据，不等于老师已经指定本项目的所有业务功能。

### 2.1 第一章课件：绪论

课件涉及：

- 数据、数据库、数据库管理系统、数据库系统四个基本概念。
- DBMS 的数据定义、数据组织/存储/管理、数据操纵、事务与运行管理、建立与维护等功能。
- 数据管理技术的发展：人工管理阶段、文件系统阶段、数据库系统阶段。
- 数据库系统的主要特点：数据结构化、共享性高且冗余度低、数据独立性高、DBMS 统一管理和控制。
- 数据安全性、完整性、并发控制和数据库恢复。
- 数据模型：概念模型、逻辑模型、物理模型。
- 信息世界基本概念：实体、属性、码、域、实体型、实体集、联系。
- E-R 模型及实体间 1:1、1:n、m:n 联系。
- 数据模型三要素：数据结构、数据操作、数据完整性约束条件。
- 层次模型、网状模型、关系模型及其特点。
- 数据库模式与实例。
- 数据库三级模式：外模式、模式、内模式。
- 两级映像：外模式/模式映像、模式/内模式映像。
- 逻辑数据独立性和物理数据独立性。
- 数据库系统组成：数据库、DBMS、应用系统、数据库管理员及相关人员。

本项目的对应方式：

- 概念模型通过 ER 图表达。
- 逻辑模式通过本文件定义的关系表表达。
- 外模式通过不同角色可见的数据视图/API 表达。
- 内模式通过 MySQL InnoDB、索引和存储策略表达。
- 外模式/模式映像体现在角色数据查询与逻辑表之间的映射。
- 模式/内模式映像由 MySQL 数据库管理系统承担。
- 具体页面和 API 不应暴露无关的物理存储细节。

### 2.2 第一章作业原文要点

已提供的《第一章作业.txt》包含以下题目：

1. 试述数据、数据库、数据库系统、数据库管理系统的概念。
2. 分别举出适合用文件系统而不是数据库系统的例子，以及适合用数据库系统的应用例子。
3. 试述数据库系统的特点。
4. 什么是概念模型？试述概念模型的作用。
5. 定义并解释概念模型中的实体、实体型、实体集、实体之间的联系。
6. 试述数据模型的概念、数据模型的作用和数据模型的三个要素。
7. 试述数据库系统三级模式结构，并说明这种结构的优点。
8. 试述数据与程序的物理独立性和逻辑独立性；为什么数据库系统具有较强的数据与程序独立性？

### 2.3 第二章课件：关系数据库

课件涉及：

- 域、笛卡尔积、元组、分量、关系、属性、码。
- 候选码、主码、全码、主属性、非主属性、外码。
- 关系的目/度、关系模式、关系数据库。
- 基本关系的性质：列同质、属性名唯一、行列次序无关、元组码唯一、分量原子化。
- 关系操作：查询、插入、删除、修改。
- 关系语言分类：关系代数、关系演算、SQL。
- 三类完整性：实体完整性、参照完整性、用户定义完整性。
- 关系代数：并、差、交、笛卡尔积、选择、投影、连接、除。
- 关系演算：元组关系演算和域关系演算等。

本项目必须在数据库设计文档中解释这些概念如何映射到实际表、约束和 SQL。不能只在 README 中罗列名词。

### 2.4 第二章第一次作业原文要点

已提供的《第二章第一次作业.txt》包含：

1. 试述关系的三个组成部分。
2. 定义并理解：
   - 域、笛卡尔积、关系、元组、属性；
   - 主码、全码、候选码、外码、主属性、非主属性；
   - 关系模式、关系、关系数据库。
3. 试述关系模型的完整性规则。在参照完整性中，什么情况下外部码属性的值可以为空？

### 2.5 第二章第二次作业图片

已提供《第二章第二次作业.png》，但当前可提取的 OCR 文本不完整，不能可靠确认题目原文。不得根据残缺 OCR 猜题、补题或编造答案。若后续开发或文档确实需要这份作业的具体内容，应要求用户提供清晰图片或可复制文本。

### 2.6 第三章第一次作业原文要点

已提供的《第三章第一次作业.txt》包含：

1. 试述 SQL 的特点。
2. 说明 DROP TABLE 时 RESTRICT 和 CASCADE 的区别：先回答定义，再结合定义举例。
3. 对关系 S(A, B, C, D) 和 T(C, D, E, F)，写出与题目查询等价的 SQL 表达式；原文件指向教材 Page 123、习题 3，但没有包含完整查询语句，不能自行编造查询条件。
4. 参照教材 Page 123、习题 4，用 SQL 建立第二章课后习题第 6 题中的 4 个表，并针对建立的 4 个表完成查询；教材题目原文未完整提供，不能虚构。

本项目应通过 SQL DDL、DML、JOIN、GROUP BY、子查询、外键约束和事务展示 SQL 能力。DROP TABLE 的 RESTRICT/CASCADE 是作业知识点，不是普通用户在系统界面中执行的业务功能。

### 2.7 课程材料使用边界

- 课件、作业和教材原件不应因为存在于对话中就自动提交到公开 GitHub。
- 不复制教材的大段文字或整份课件。
- 项目文档可以用自己的话解释数据库概念，并说明本项目的具体设计。
- 对于教材页码、题目内容或课件中未能读取的图表，不得猜测。
- 若某一设计不是课件或作业明确要求，必须标注为“项目设计决策”。

---

## 3. 技术栈与工程约束

### 3.1 已确定的基线技术栈

| 层次 | 技术 | 用途 |
|---|---|---|
| 前端框架 | React 19 | 页面和交互 |
| 前端语言 | TypeScript | 类型约束 |
| 构建工具 | Vite | 开发和构建 |
| 样式 | Tailwind CSS | 样式体系 |
| UI 组件 | shadcn/ui | 表单、弹窗、表格等基础组件 |
| 动效组件 | ReactBits | 可选，仅少量使用 |
| 后端语言 | Java 19 | 业务逻辑 |
| 后端框架 | Spring Boot 3.x | REST API |
| 安全 | Spring Security | 身份认证、会话和授权 |
| 数据访问 | JdbcTemplate | 显式 SQL |
| 数据库 | MySQL 9.1.0 | 关系数据存储 |
| 数据库迁移 | Flyway | 版本化管理数据库结构 |
| 构建 | Maven Wrapper | 后端构建 |
| 浏览器测试 | Playwright | 实际界面验收 |

版本要求：

- JDK：项目基线为 19。
- Node.js：22.20 或更新版本。
- npm：使用随 Node.js 安装的版本，记录实际版本。
- MySQL：项目基线为 9.1.0。
- Spring Boot：选用与 JDK 19、MySQL Connector/J 和 Flyway 兼容的稳定 3.x 版本，并在 pom.xml 中固定版本，不使用动态版本。
- 所有依赖都应锁定或记录版本，不使用不确定的 latest。

注意：JDK 19 不是 LTS 版本。当前项目先遵循已讨论的 JDK 19 基线；如果依赖兼容性、安全维护或部署环境使其不合适，Codex 可以提出迁移到 JDK 21 LTS 的建议，但必须记录原因、兼容性验证和迁移影响，不得悄悄修改项目基线。

MySQL 9.1.0 也必须实际验证与 Connector/J、Flyway 和 SQL 语法的兼容性。如果安装环境无法提供该版本，先记录实际版本与差异，再提出兼容替代方案，不要伪称已经在 9.1.0 上测试。

### 3.2 后端必须使用 JdbcTemplate

- 不使用 JPA/Hibernate 作为主要数据访问方式。
- SQL 必须显式、可阅读、可检查。
- 所有用户输入值必须使用参数化查询。
- 不允许通过字符串拼接用户输入构造 WHERE、INSERT、UPDATE 或 DELETE。
- ORDER BY、列名、表名等不能直接作为 JDBC 参数绑定的内容，必须通过后端白名单映射。
- 复杂查询应在 Repository 中集中管理，并在设计文档中说明用途。
- 使用 RowMapper 或等价方式将查询结果映射为 DTO。
- 事务边界放在 Service 层，使用 Spring 的事务机制。
- 不要为了“面向对象”而把 SQL 藏进大量无意义抽象。

### 3.3 架构

采用前后端分离的单体应用：

- React 前端负责展示和交互。
- Spring Boot 后端负责认证、授权、校验、业务规则、SQL 和事务。
- MySQL 负责持久化和关系约束。
- 前后端通过 JSON REST API 通信。
- 不采用微服务。
- 不引入 Redis、消息队列或其他非必要基础设施。
- 开发环境优先支持 Windows 10/11 + PowerShell。
- 使用 Maven Wrapper，不要求用户全局安装 Maven。

### 3.4 文件数量与代码组织

目标是清晰、少而合理，不是机械追求最少文件：

- 主要生产业务源文件目标约 20–25 个；测试、配置、迁移 SQL 和文档不计入该目标。
- 不要为每张表机械创建 Controller、Service、Repository 三件套。
- 不要把每个简单 DTO 都拆成一个独立文件；可按领域合理组织 Java Record。
- 不要将所有业务逻辑塞进一个数千行巨型文件。
- 单个文件职责应明确；如果文件持续超过约 500 行或出现多种无关职责，应考虑按业务边界拆分。
- 只有当拆分确实提升可读性、测试性或复用性时才拆分。
- 不引入只转发一行代码、没有独立价值的包装类。
- 所有新增文件必须有明确用途。

建议目录：

~~~text
ouc-academic-system/
├── AGENTS.md
├── README.md
├── .gitignore
├── .env.example
├── frontend/
│   ├── package.json
│   ├── package-lock.json
│   └── src/
│       ├── main.tsx
│       ├── App.tsx
│       ├── api.ts
│       ├── auth.tsx
│       ├── Layout.tsx
│       ├── LoginPage.tsx
│       ├── AdminPage.tsx
│       ├── TeacherPage.tsx
│       ├── StudentPage.tsx
│       └── styles.css
├── backend/
│   ├── pom.xml
│   ├── mvnw
│   ├── mvnw.cmd
│   └── src/
│       ├── main/
│       │   ├── java/com/ouc/academic/
│       │   │   ├── Application.java
│       │   │   ├── config/SecurityConfig.java
│       │   │   ├── controller/AuthController.java
│       │   │   ├── controller/AdminController.java
│       │   │   ├── controller/TeacherController.java
│       │   │   ├── controller/StudentController.java
│       │   │   ├── controller/GlobalExceptionHandler.java
│       │   │   ├── service/AuthService.java
│       │   │   ├── service/AdminService.java
│       │   │   ├── service/TeacherService.java
│       │   │   ├── service/StudentService.java
│       │   │   ├── service/PermissionService.java
│       │   │   ├── service/TotpService.java
│       │   │   ├── repository/AccountRepository.java
│       │   │   ├── repository/AcademicRepository.java
│       │   │   └── dto/ApiDtos.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/
│       └── test/
├── database/
│   └── demo-data.sql
├── docs/
│   ├── PROJECT_SPEC.md
│   ├── DATABASE_DESIGN.md
│   ├── SECURITY_DESIGN.md
│   └── DECISIONS.md
└── scripts/
~~~

这是建议结构，不要求机械照抄。如果 Codex 发现更清晰且文件数量仍然合理的结构，可以调整，并在 docs/DECISIONS.md 记录理由。

---

## 4. 数据库模式：第一版基线

### 4.1 数据库名称与基本约定

- 数据库名称：ouc_academic。
- 默认字符集：utf8mb4。
- 默认排序规则：选择 MySQL 9.1.0 支持、适合中文和大小写比较需求的 utf8mb4 collation，并记录选择。
- 核心业务表使用 InnoDB。
- 所有物理表名统一使用小写 snake_case，避免 Windows 与 Linux 对表名大小写处理差异。
- 逻辑关系名在文档中可使用 Student、Course、SC 等课程常用写法。
- 所有主键、外键、唯一约束和 CHECK 约束都必须在数据库层实际建立，不能只依赖前端校验。
- 内部自增 ID 使用 BIGINT UNSIGNED（角色 ID 可使用 SMALLINT UNSIGNED）。
- 学号和课程号不是自增内部 ID，采用人工/管理员指定的 9 位正整数。
- 学号、课程号范围为 100000000–999999999。
- 主键一旦被引用，不允许通过普通业务接口修改。

### 4.2 核心业务表

第一版基线为 10 张表。除非发现真实的数据完整性或功能问题，不要随意增加表。

#### 表 1：student（学生）

| 字段 | 类型 | 约束 | 含义 |
|---|---|---|---|
| sno | BIGINT UNSIGNED | PK、9 位范围 CHECK | 学号 |
| sname | VARCHAR(50) | NOT NULL | 姓名 |
| ssex | TINYINT UNSIGNED | NOT NULL、CHECK IN (0,1) | 性别编码 |
| sage | TINYINT UNSIGNED | NOT NULL、CHECK 0–120 | 年龄 |
| sdept | VARCHAR(50) | NOT NULL | 所属院系 |
| class_id | BIGINT UNSIGNED | NOT NULL、FK | 所属班级 |
| account_id | BIGINT UNSIGNED | NOT NULL、UNIQUE、FK | 登录账号 |
| profile_kind | VARCHAR(7) ASCII/BINARY | NOT NULL、默认STUDENT、CHECK恒为STUDENT | 与account_id组成复合FK |

项目编码约定：ssex=0 表示男，ssex=1 表示女。此编码属于项目约定，不是课件要求；必须在数据库设计文档和前端表单中保持一致。如果 Codex 认为该编码不利于扩展，可改用更合适的类型，但必须记录迁移和兼容影响。

#### 表 2：course（课程）

| 字段 | 类型 | 约束 | 含义 |
|---|---|---|---|
| cno | BIGINT UNSIGNED | PK、9 位范围 CHECK | 课程号 |
| cname | VARCHAR(100) | NOT NULL | 课程名称 |
| cpno | BIGINT UNSIGNED | NULL、FK 指向 course.cno | 直接先修课程 |
| ccredit | DECIMAL(3,1) | NOT NULL、CHECK > 0 | 学分 |

- cpno 为 NULL 表示没有直接先修课程。
- cpno 不允许等于本课程 cno。
- cpno 非空时必须引用真实课程。
- 删除被其他课程引用的先修课程必须被 RESTRICT 阻止。
- 多步依赖必须防环。所有课程创建、删除和先修修改首先在事务中锁定固定ADMIN角色行，再以当前读沿cpno遍历并检查visited，持锁到提交（D02）。自环CHECK/FK不能阻止任意直接SQL形成多步环；Service协议的参考并发测试不能冒充已实现业务接口。

#### 表 3：sc（学生选课与成绩）

| 字段 | 类型 | 约束 | 含义 |
|---|---|---|---|
| sno | BIGINT UNSIGNED | PK 组成部分、NOT NULL、FK | 学号 |
| cno | BIGINT UNSIGNED | PK 组成部分、NOT NULL、FK | 课程号 |
| grade | DECIMAL(5,2) | NULL、CHECK 0–100 | 成绩 |

- 联合主键为 (sno, cno)。
- sno 引用 student.sno。
- cno 引用 course.cno。
- grade 允许 NULL，表示尚未录入成绩。
- 非空成绩必须在 0–100 之间。
- 联合主键防止同一学生重复选同一课程。
- 选课记录本身代表学生与课程之间的多对多联系。

#### 表 4：academic_class（班级）

| 字段 | 类型 | 约束 | 含义 |
|---|---|---|---|
| class_id | BIGINT UNSIGNED | PK、AUTO_INCREMENT | 班级内部 ID |
| class_name | VARCHAR(80) | NOT NULL | 班级名称 |
| enrollment_year | SMALLINT UNSIGNED | NOT NULL、合理年份 CHECK | 入学年份 |

- 对 (class_name, enrollment_year) 建立 UNIQUE；年份CHECK 1900–2100，班名trim后非空。
- 一个班级可以有多个学生。
- 一个学生在第一版中只属于一个班级。

#### 表 5：teacher（教师）

| 字段 | 类型 | 约束 | 含义 |
|---|---|---|---|
| teacher_id | BIGINT UNSIGNED | PK、AUTO_INCREMENT | 教师内部 ID |
| tname | VARCHAR(50) | NOT NULL | 教师姓名 |
| tdept | VARCHAR(50) | NOT NULL | 所属院系 |
| account_id | BIGINT UNSIGNED | NOT NULL、UNIQUE、FK | 登录账号 |
| profile_kind | VARCHAR(7) ASCII/BINARY | NOT NULL、默认TEACHER、CHECK恒为TEACHER | 与account_id组成复合FK |

#### 表 6：teacher_class（教师—班级关系）

| 字段 | 类型 | 约束 | 含义 |
|---|---|---|---|
| teacher_id | BIGINT UNSIGNED | PK 组成部分、FK | 教师 ID |
| class_id | BIGINT UNSIGNED | PK 组成部分、FK | 班级 ID |

- 联合主键为 (teacher_id, class_id)。
- 表示教师与班级的多对多联系。
- 同一教师可以负责多个班级。
- 同一班级可以分配多个教师。
- 不能重复建立同一教师与同一班级的关系。

### 4.3 账号与权限表

#### 表 7：sys_account（账号）

建议字段：

| 字段 | 类型 | 约束/说明 |
|---|---|---|
| account_id | BIGINT UNSIGNED | PK、AUTO_INCREMENT |
| username | VARCHAR(64) | NOT NULL、UNIQUE |
| password_hash | VARCHAR(255) | NOT NULL，只保存 Argon2id 哈希 |
| status | VARCHAR/ENUM | ACTIVE 或 DISABLED |
| profile_kind | VARCHAR(7) ASCII/BINARY | NONE/STUDENT/TEACHER；UNIQUE(account_id,profile_kind)供复合FK引用 |
| must_change_password | BOOLEAN | 初次登录或重置后必须修改 |
| totp_secret_encrypted | VARBINARY | TOTP 密钥密文；非明文 |
| totp_enabled | BOOLEAN | 是否完成 TOTP 绑定 |
| totp_last_used_step | BIGINT | 可空，非负，已消费时间步，防并发重放 |
| auth_version | BIGINT UNSIGNED | 默认0；密码、角色、状态、档案或TOTP变化时递增，Session逐请求核对 |
| failed_login_count | SMALLINT UNSIGNED | 登录失败计数 |
| locked_until | DATETIME | 临时锁定截止时间，可空 |
| last_login_at | DATETIME | 最近成功登录时间，可空 |
| created_at | DATETIME/TIMESTAMP | 创建时间 |
| updated_at | DATETIME/TIMESTAMP | 更新时间 |

- username为3–64位ASCII，首字母数字、后续字母数字._-；服务端trim后Locale.ROOT转小写，数据库ascii_general_ci UNIQUE且区分大小写的正则CHECK强制规范值。业务中文用utf8mb4_0900_ai_ci，编码字段ascii_bin。
- 不保存明文密码。
- 管理者必须启用 TOTP 双因素认证。
- TOTP 密钥必须使用独立环境密钥进行加密后存储。
- 普通用户没有 TOTP 密钥时相关字段允许 NULL。
- 禁止将 TOTP 密钥、验证码、恢复码或密码写入日志。

#### 表 8：sys_role（角色）

建议字段：

- role_id：SMALLINT UNSIGNED，主键，自增。
- role_code：VARCHAR(20)，唯一且非空，固定为 ADMIN、TEACHER、STUDENT。
- role_name：VARCHAR(50)，非空，显示名称。
- description：VARCHAR(255)，可空。

初始化时通过 Flyway 插入三种基础角色。角色编码属于系统契约，不能随意修改。

#### 表 9：sys_account_role（账号—角色关系）

- account_id：BIGINT UNSIGNED，外键。
- role_id：SMALLINT UNSIGNED，外键。
- 联合主键 (account_id, role_id)。
- 一个账号可有多个角色。
- 同一个账号与同一个角色不能重复关联。
- 删除/停用账号时必须正确处理角色关联；优先停用账号，不要物理删除。

#### 表 10：sys_audit_log（审计日志）

建议字段：

- audit_id：BIGINT UNSIGNED，主键，自增。
- actor_account_id：BIGINT UNSIGNED，可空，外键指向 sys_account。
- action：VARCHAR(80)，操作名称。
- target_type：VARCHAR(50)，目标类型，可空。
- target_id：VARCHAR(100)，目标标识，可空。
- outcome：SUCCESS 或 FAILURE。
- detail_json：JSON，可空，只允许写入不敏感的结构化摘要。
- client_ip：VARCHAR(45)，可空；如记录 IP，必须在安全设计中说明用途和保留策略。
- created_at：DATETIME/TIMESTAMP，非空。

审计日志至少覆盖：

- 登录成功和失败。
- 管理者创建、修改、停用账号。
- 角色分配和角色切换。
- 学生、教师、班级、课程的增删改。
- 选课创建和删除。
- 成绩录入、修改和清空。
- 重要的越权拒绝和异常安全事件。

禁止记录密码、密码哈希、TOTP 密钥、完整认证 Cookie、会话 ID、API Key 或其他认证秘密。日志不能作为存储用户隐私资料的替代品。

### 4.4 关系与基数

必须在 docs/DATABASE_DESIGN.md 中提供 ER 图，并解释以下关系：

- academic_class 1 : N student。
- teacher M : N academic_class，通过 teacher_class 实现。
- student M : N course，通过 sc 实现。
- course 与自身存在先修课程自关联：一个课程可以被多个后续课程引用；cpno 允许为空。
- sys_account 与 student 为 1 : 0..1（student.account_id UNIQUE）。
- sys_account 与 teacher 为 1 : 0..1（teacher.account_id UNIQUE）。
- sys_account M : N sys_role，通过 sys_account_role 实现。
- sys_account 1 : N sys_audit_log（系统级操作可允许 actor_account_id 为空）。

账号互斥由D01类型判别、CHECK和复合FK实现；Service仍锁账号并维护角色/档案一致性。原来仅事务内查重的方案存在并发漏洞，不能恢复为无锁检查。

### 4.5 外键与删除策略

- Student → Class：ON DELETE RESTRICT。
- Student → Sys_Account：ON DELETE RESTRICT。
- Teacher → Sys_Account：ON DELETE RESTRICT。
- SC → Student：ON DELETE RESTRICT。
- SC → Course：ON DELETE RESTRICT。
- Teacher_Class → Teacher/Class：ON DELETE RESTRICT。
- Course.cpno → Course.cno：ON DELETE RESTRICT。
- Sys_Account_Role → Sys_Account/Sys_Role：优先 RESTRICT。
- Sys_Audit_Log.actor_account_id：如果允许物理删除账号，使用 SET NULL 保留日志；但产品层优先停用账号，不提供普通物理删除。

禁止在学生、课程、选课等核心关系上使用可能导致大范围数据丢失的级联删除。删除被引用的学生、课程、班级或教师时，后端应给出明确原因，并指导管理员先处理关联记录。

### 4.6 索引

至少考虑：

- student.class_id。
- student.sdept。
- teacher_class.class_id。
- teacher_class.teacher_id。
- sc.cno。
- sc.sno（联合主键的最左前缀已覆盖时，不重复创建相同索引）。
- sys_account.username UNIQUE。
- sys_account_role.role_id。
- sys_audit_log.created_at。
- sys_audit_log.actor_account_id。

不要盲目建立重复索引。对新增索引说明它服务的查询、写入成本和必要性。必要时用 EXPLAIN 验证。

### 4.7 数据库事务

以下操作必须使用事务：

- 创建学生档案、账号和角色绑定。
- 创建教师档案、账号和角色绑定。
- 创建管理者账号和角色绑定。
- 更新账号角色和业务档案绑定。
- 创建选课记录并写入对应审计日志。
- 修改成绩并写入审计日志。
- 修改教师—班级分配关系。
- 任何需要同时修改多张表的业务操作。

任一步骤失败，相关业务写入应整体回滚，不能留下半成品账号或孤立关系。

### 4.8 关系完整性验收

必须编写实际数据库测试：

- 主键不能重复、不能为 NULL。
- sno、cno 必须在 9 位范围内。
- 重复的 (sno,cno) 选课记录必须失败。
- SC 引用不存在的学生或课程必须失败。
- Student 引用不存在的班级必须失败。
- Teacher_Class 引用不存在的教师或班级必须失败。
- Cpno 非空时必须引用存在的课程。
- Cpno 不得等于自身课程号。
- Grade 可以为 NULL，非空时必须在 0–100。
- Sage 必须在 0–120。
- Ccredit 必须大于 0。
- 删除仍被引用的学生、课程、班级、教师必须被阻止。
- 账号角色重复关联必须失败。
- 同一账号不得绑定 Student 与 Teacher 两种档案。
- 事务中途失败必须回滚所有相关写入。

---

## 5. 角色数据访问矩阵

| 数据 | ADMIN | TEACHER | STUDENT |
|---|---|---|---|
| 全部学生 | 读写 | 否 | 否 |
| 全部教师 | 读写 | 否 | 否 |
| 全部班级 | 读写 | 否 | 否 |
| 全部课程 | 读写 | 否 | 否 |
| 全部选课与成绩 | 读写 | 否 | 否 |
| 账号与角色管理 | 读写 | 否 | 否 |
| 安全审计日志 | 读取 | 否 | 否 |
| 本人教师资料 | 可管理 | 只读 | 否 |
| 本人负责班级 | 可管理 | 只读 | 否 |
| 负责班级学生 | 可管理 | 只读 | 否 |
| 负责班级学生选课/成绩 | 可管理 | 只读 | 否 |
| 本人学生资料 | 可管理 | 否 | 只读 |
| 本人所在班级 | 可管理 | 按负责关系查看 | 只读 |
| 本人班级教师 | 可管理 | 按负责关系查看 | 只读 |
| 本人课程和成绩 | 可管理 | 按负责班级查看 | 只读 |

注意：

- ADMIN 可以访问全局数据。
- TEACHER 的所有班级范围必须通过登录账号绑定的 teacher_id 和 teacher_class 关系推导。
- STUDENT 的所有个人范围必须通过登录账号绑定的 student.sno 推导（没有student_id字段）。
- 不允许由前端提供任意 sno 或 teacher_id 来决定“本人”是谁。
- 如果教师查询学生成绩，必须同时验证该学生属于教师负责的班级。
- 如果学生查询课程成绩，必须同时验证 SC.sno 等于当前账号绑定的学号。
- 返回给前端的 DTO 只包含当前页面需要的字段，不返回密码哈希、TOTP 密文、登录失败计数等内部字段。

---

## 6. API 设计基线

API 可以在实现中合理调整，但必须维持相同的权限语义，并在 README 或 docs/API.md 中维护完整清单。

### 6.1 认证接口

- POST /api/auth/login
- GET /api/auth/csrf（匿名可取，返回token/headerName，所有非安全方法均须验证）
- POST /api/auth/mfa/verify
- POST /api/auth/totp/enroll
- POST /api/auth/totp/verify-enrollment
- POST /api/auth/logout
- GET /api/auth/me
- POST /api/auth/password/change
- POST /api/auth/role

要求：

- 登录成功后返回当前账号、可用角色和当前角色，不返回敏感字段。
- 管理者登录必须完成 TOTP。
- 首次登录或管理员重置密码后必须修改密码。
- 管理者首次使用时必须完成 TOTP 绑定后才能访问管理功能。
- 角色切换由服务端验证并写入会话。
- 退出登录必须使服务端会话失效。

### 6.2 管理者接口

建议包括：

- GET /api/admin/dashboard
- GET/POST /api/admin/students
- GET/PUT/DELETE /api/admin/students/{sno}
- GET/POST /api/admin/teachers
- GET/PUT/DELETE /api/admin/teachers/{teacherId}
- GET/POST /api/admin/classes
- GET/PUT/DELETE /api/admin/classes/{classId}
- GET/POST /api/admin/courses
- GET/PUT/DELETE /api/admin/courses/{cno}
- GET/POST /api/admin/enrollments
- PATCH/DELETE /api/admin/enrollments/{sno}/{cno}
- GET /api/admin/accounts
- POST /api/admin/accounts
- PATCH /api/admin/accounts/{accountId}/status
- POST /api/admin/accounts/{accountId}/reset-password
- GET /api/admin/audit-logs
- PUT /api/admin/accounts/{accountId}/roles（完整替换已有功能中的角色分配）
- PUT /api/admin/accounts/{accountId}/profile（档案绑定/解绑，同事务维护角色）
- PUT /api/admin/teachers/{teacherId}/classes（教师班级分配）

以上均为计划API，当前实现状态与完整DTO/错误码清单见docs/PROJECT_SPEC.md。含ADMIN的多角色账号不能经低权限入口绕过MFA；保护最后一个ACTIVE管理员。
所有角色/账号启停变更先锁ADMIN角色锚再锁账号，以当前读检查最后ACTIVE管理员，避免并发归零。档案account_id非空，解绑必须原子转绑替代空闲账号或按领域删除流程明确删除无引用档案，不能留孤立档案；请求契约见PROJECT_SPEC。

### 6.3 教师接口

建议包括：

- GET /api/teacher/me
- GET /api/teacher/classes
- GET /api/teacher/classes/{classId}/students
- GET /api/teacher/classes/{classId}/students/{sno}/courses

### 6.4 学生接口

建议包括：

- GET /api/student/me
- GET /api/student/me/class
- GET /api/student/me/class/teachers
- GET /api/student/me/courses

### 6.5 API 通用要求

- 统一 JSON 响应格式和错误结构。
- 对请求参数进行服务端校验。
- 分页参数设置上限，默认页大小合理，最大页大小不超过 100。
- 搜索字符串限制长度。
- 排序字段采用白名单。
- 不向客户端返回 SQL、堆栈、数据库凭据或内部异常细节。
- 401 表示未认证，403 表示已认证但无权限，404 表示资源不存在；必要时对敏感资源避免泄露其存在性。
- 修改接口必须验证资源归属和当前角色。
- 对关键写操作记录审计日志。
- API 的 HTTP 状态码、请求/响应 DTO 和错误码必须写入文档。

---

## 7. 页面、交互与视觉要求

### 7.1 整体视觉

- 采用中国海洋大学主题的蓝白色视觉方向，但不要擅自宣称某个自选 HEX 值就是学校官方标准色。
- 主色为稳重的海洋蓝，搭配白色、浅灰和少量浅蓝。
- 页面信息层次清楚，优先保证可读性和操作效率。
- 采用清晰的侧边栏、顶部账号区、页面标题、数据表格和表单。
- 统计卡片用于真正重要的统计数据，不要把每个字段都做成卡片。
- 圆角、阴影和边框保持克制、统一。
- 不要做成千篇一律的 SaaS 后台模板；视觉设计应围绕大学教务场景。
- 不要过度使用渐变、玻璃拟态、装饰图标和动画。
- 动效应少量、快速、可关闭，不能影响表格、表单和低性能设备。
- 遵守 prefers-reduced-motion。
- 适配常见桌面尺寸，并保证窄屏基本可用。
- 使用语义化 HTML、键盘可操作控件、可见焦点、合理的 ARIA 标签和足够的颜色对比度。

### 7.2 校徽和品牌素材

- 不得伪造校徽或使用错误校徽。
- 只有在用户提供或能够确认来源与使用权限的官方素材时，才使用校徽图片。
- 没有可用校徽时，使用“中国海洋大学 / OUC”文字标识，不要用生成的图案冒充官方校徽。
- 项目必须标明是课程演示项目，不是学校官方服务。

### 7.3 页面结构

公共页面：

- 登录页。
- 管理者 TOTP 验证/首次绑定页。
- 首次登录修改密码页。
- 账号信息/修改密码。
- 退出登录。
- 无权限、页面不存在和系统错误页面。

管理者页面：

- 数据总览。
- 学生管理。
- 教师管理。
- 班级管理。
- 课程管理。
- 选课与成绩。
- 账号管理。
- 安全审计。

教师页面：

- 我的资料。
- 我的班级。
- 班级学生。
- 学生选课与成绩查询。

学生页面：

- 我的资料。
- 我的班级。
- 班级教师。
- 我的课程与成绩。

### 7.4 表格和表单

- 所有表格应支持合理分页、加载状态、空状态和错误状态。
- 查询条件要有明确的重置方式。
- 删除等危险操作必须二次确认，并说明影响。
- 受外键保护的记录不能只显示“删除失败”，应提示具体关联原因。
- 表单使用清晰标签、字段级校验和服务端错误提示。
- 成绩输入允许清空为 NULL，但不允许 101、负数或非数值。
- 学号和课程号应校验 9 位范围。
- 不允许把真实学生资料作为页面占位内容。
- 演示数据必须明显为虚构数据。

### 7.5 React 代码要求

- 组件按业务职责组织，不要全部堆在 App.tsx。
- API 调用统一封装。
- 认证状态集中管理。
- 不把密码、TOTP 秘密、会话令牌写入 localStorage。
- 不要为每个小组件创建不必要的状态管理库。
- 依照 React 最佳实践避免不必要的重复渲染、重复请求和数据获取瀑布。
- 不要用大量 useEffect 代替明确的数据流。
- 表单状态和服务端数据状态应区分。
- 发生 401 时统一处理登录失效；发生 403 时展示权限不足，不得假装请求成功。

---

## 8. 安全设计要求

本项目虽为课程演示系统，仍必须把安全作为真实工程约束。以下策略是项目安全基线，不代表系统已经通过安全认证。

### 8.1 密码

- 使用 Argon2id，不保存明文密码或可逆加密密码。
- 参数基线至少参考 OWASP 推荐的 Argon2id 配置：19 MiB 内存、2 次迭代、并行度 1；应在目标机器上实测性能。
- 学生/教师密码最少 15 位；管理者密码最少 16 位；最大长度 128 位。
- 不强制机械的大小写/数字/符号组合规则。
- 拒绝常见弱密码和项目内置默认密码。
- 不在日志、异常、审计详情、URL、持久存储或全局前端状态中记录密码；表单控件及当前请求短暂持有，请求结束清空。
- 密码重置后必须要求用户首次登录修改。
- 密码修改成功后撤销其他有效会话，或采用同等强度的会话失效策略。
- 如果未来接入泄露密码检查，只能采用不泄露明文密码的安全方式；第一版可以使用本地弱密码黑名单，不得声称本地列表覆盖全部泄露密码。

以上长度属于项目安全策略，不是老师作业要求。

### 8.2 管理者双因素认证

- 管理者必须启用 TOTP。
- 首次管理员登录只能进入密码修改和 TOTP 绑定流程；未完成绑定不能访问管理业务接口。
- TOTP 秘钥必须加密存储，建议 AES-256-GCM。
- 加密密钥通过环境变量注入，不能提交到 Git。
- 生成二维码/手动密钥时，只能在绑定流程中短暂展示；不要写入日志。
- TOTP 验证应允许合理时钟偏差并防止同一时间窗口验证码重复使用。
- 30秒时间步、6位、前后各一步容差；锁账号原子更新totp_last_used_step，绑定确认同时消费该步。密文启用一致性由CHECK约束；实际算法和HTTP流程待阶段2实现。
- 如实现恢复码，恢复码只保存哈希，并且只能使用一次。
- 普通学生和教师第一版不强制 TOTP；后续可扩展。

### 8.3 登录与会话

- 使用 Spring Security 管理认证和授权。
- 第一版优先采用服务端 Session，不将 JWT 或会话令牌放在 localStorage。
- Cookie 设置 HttpOnly、合理 SameSite；生产环境必须 Secure。
- 开发环境如需 HTTP，可以仅对 localhost 关闭 Secure，并在 README 明确说明。
- 启用 CSRF 防护，不能为了让前端请求方便而无条件关闭。
- CORS 只允许明确的前端来源，不允许生产环境使用任意来源通配符。
- 登录失败提示不得暴露“用户名存在但密码错误”等账号枚举信息。
- 对账号和来源 IP 进行登录限流；账号失败计数和临时锁定可持久化，IP 限流可在单实例内存实现。
- 异常频率请求可触发额外验证；第一版不需要引入第三方验证码服务。
- 退出登录必须使服务端 Session 失效。
- 角色切换必须由服务端校验，不得只改前端状态。
- Session仅一个active_role，所有角色集合不能直接合并为当前请求权限；空闲30分钟、绝对8小时、受限流程5分钟。认证/角色切换旋转会话ID并刷新CSRF。每请求验证auth_version和账号状态，关键写事务内再次锁定复核。

### 8.4 授权与防越权

- 默认拒绝，显式允许。
- Controller 层和 Service 层都要明确权限边界；不能只在前端隐藏按钮。
- 管理者接口必须要求 ADMIN 当前角色。
- 教师接口必须要求 TEACHER 当前角色，并验证 teacher_id 与班级分配关系。
- 学生接口必须要求 STUDENT 当前角色，并从当前账号绑定关系推导 sno。
- 不允许信任客户端提交的“本人学号”或“本人教师 ID”。
- 对 IDOR（不安全直接对象引用）进行测试。
- 多角色账号切换后，旧角色权限必须立即失效。
- 禁止将未授权查询结果先返回前端再由前端过滤。

### 8.5 SQL 注入与输入校验

- 所有 SQL 值使用 PreparedStatement/JdbcTemplate 参数。
- 禁止拼接用户输入。
- 排序字段、动态列名和动态表名使用白名单。
- 所有 DTO 使用 Bean Validation 或等价服务端校验。
- 对文本长度、数字范围、分页、排序、搜索条件进行限制。
- 不能只依赖浏览器表单校验。
- 对 SQL 注入测试字符串进行真实接口测试。

### 8.6 防爬取和资源滥用

- 所有列表必须分页，最大页大小不超过 100。
- 需要认证的个人资料和成绩不能公开访问。
- 对登录、搜索、导出和高成本查询设置速率限制。
- 对不必要的批量查询和超大响应进行限制。
- 记录异常访问和越权尝试。
- 不声称能够彻底阻止所有自动化爬取；目标是降低未授权批量获取风险。

### 8.7 数据库账号和配置

- 应用连接 MySQL 时不得使用 root。
- 推荐区分 Flyway 迁移账号和运行时应用账号。
- 运行时应用账号只获得业务所需的 SELECT、INSERT、UPDATE、DELETE 等权限。
- DDL 权限仅供迁移流程使用，不应默认授予普通应用账号。
- 所有密钥、密码、数据库连接秘密通过环境变量或本机未跟踪配置提供。
- 生产部署使用 TLS。
- 安全响应头应合理配置；生产环境启用 HSTS。
- 生产错误响应不得返回堆栈或数据库异常细节。

---

## 9. 环境配置与运行约定

### 9.1 开发环境

优先支持：

- Windows 10/11。
- PowerShell。
- JDK 19。
- Node.js 22.20+。
- MySQL 9.1.0。
- Git。
- VS Code。
- Maven Wrapper。

README 必须提供逐步检查命令：

~~~powershell
java -version
node -v
npm -v
mysql --version
git --version
~~~

### 9.2 环境变量

后端至少需要以下环境变量，具体命名可以调整，但必须统一：

- DB_HOST
- DB_PORT
- DB_NAME
- DB_USERNAME
- DB_PASSWORD
- FLYWAY_USERNAME
- FLYWAY_URL（独立迁移URL，与运行账号分离）
- FLYWAY_PASSWORD
- APP_ENCRYPTION_KEY
- FRONTEND_ORIGIN
- SERVER_PORT
- COOKIE_SECURE

前端可以使用：

- VITE_API_BASE_URL

注意：

- VITE_ 前缀变量会进入前端构建产物，绝不能放任何秘密。
- .env.example 只允许放变量名称和无效示例值。
- Spring Boot 不会自动读取任意格式的 .env 文件。除非项目显式实现并测试 dotenv 加载，否则 README 应要求用户在 PowerShell 环境变量中设置配置，不能误导用户以为复制 .env 就一定生效。
- APP_ENCRYPTION_KEY 应是随机生成的 32 字节密钥并按实现要求编码。
- 不得在 README、AGENTS.md、application.yml 或代码中写真实密码和真实密钥。
- .env 必须加入 .gitignore；.env.example 可以提交。

### 9.3 数据库初始化

README 必须说明：

1. 安装并启动 MySQL。
2. 创建 ouc_academic 数据库，字符集使用 utf8mb4。
3. 创建低权限运行账号。
4. 创建仅供 Flyway 使用的迁移账号。
5. 设置本机环境变量。
6. 通过 Flyway 自动执行版本化迁移。
7. 检查 10 张表和角色初始化结果。
8. 通过安全的一次性引导流程创建首个管理员。
9. 登录管理员并完成改密与 TOTP 绑定。

禁止在 README 中给出可直接用于公网的默认管理员账号密码。

### 9.4 首个管理员初始化

- 不允许在代码、SQL、README 或演示数据中硬编码 admin/admin 等默认凭据。
- 提供一次性命令行引导流程创建首个管理员账号。
- 仅当数据库中不存在 ADMIN 账号时允许执行。
- 密码通过隐藏输入或受保护环境变量读取，不得回显。
- 创建后必须要求首次修改密码并绑定 TOTP。
- 引导命令重复执行时必须安全失败，不能覆盖现有管理员。
- 如果实现中需要临时凭据，必须随机生成、一次性展示并强制修改；不得将凭据提交到仓库。

---

## 10. Flyway 与数据库迁移

- 数据库结构必须由 Flyway 版本化迁移管理。
- 初始迁移创建核心表、主键、外键、CHECK、UNIQUE 和索引。
- 角色初始化作为明确迁移。
- 不允许让应用启动时通过临时 Java 代码随意建表。
- 不允许同时维护两套互相冲突的建表 SQL。
- Flyway 版本化迁移文件命名清晰，例如 V1__create_core_tables.sql、V2__seed_roles.sql。
- 一旦某个版本迁移已在其他环境执行，不得直接修改旧迁移文件；应新增后续迁移。
- 不得为了修复结构而直接 DROP DATABASE 或删除用户数据。
- 破坏性变更必须有数据迁移方案、备份要求和回滚说明。
- 在本机全新数据库上验证从空库到最新版本的完整迁移。
- 当前阶段1验证工程固定Flyway13.12.2、Connector/J9.1.0、Maven3.9.11、Java release19；旧11.7.2的MySQL版本警告已通过更换固定版本并实测处理。Boot3.5.16仅为下一阶段候选。运行身份无DDL/角色安全字段写入/审计改删；sys_role仅SELECT加UPDATE(description)列级授权，满足MySQL9.1行锁条件，该例外已由低权限测试验证。迁移独立执行，未来应用启动关闭自动迁移。
- README 说明如何查看迁移状态以及迁移失败时如何排查。
- 数据库初始化、迁移和演示数据导入必须分开说明。

---

## 11. README.md 必须达到的标准

README 使用简体中文，必须是一份用户能够独立完成安装、配置、运行和测试的说明书，不能只有项目介绍。

至少包含：

1. 项目名称、定位、非官方声明。
2. 项目目标和功能概览。
3. 技术栈及版本。
4. 系统架构图。
5. 三种角色及权限矩阵。
6. 数据库 ER 图。
7. 10 张表的字段、主键、外键和约束说明。
8. 数据完整性和事务说明。
9. 安全设计摘要。
10. Windows 10/11 环境准备。
11. JDK、Node.js、MySQL、Git 版本检查。
12. 数据库创建与账号权限配置。
13. 环境变量配置。
14. Flyway 迁移。
15. 首个管理员创建。
16. 后端启动。
17. 前端启动。
18. 浏览器访问地址和默认端口。
19. 三种角色的操作说明。
20. API 主要接口说明或 API 文档链接。
21. 单元测试、集成测试和浏览器测试命令。
22. 已完成、未完成和已知限制。
23. 常见问题：数据库连接、端口占用、CORS、Cookie/CSRF、迁移失败、依赖安装失败。
24. 安全提醒：不要提交真实凭据和真实学生数据。
25. 项目截图（只有真实运行并验收后才添加）。

README 中的“已完成”必须由真实代码和测试支持。未实现的功能应明确标记为计划中，不能把设计文档写成已完成系统。

---

## 12. 必须建立的设计文档

Codex 在第一阶段创建：

### docs/PROJECT_SPEC.md

包含：

- 项目定位。
- 目标用户。
- 功能范围。
- 非目标范围。
- 三种角色的页面和功能。
- 业务流程。
- 验收标准。

### docs/DATABASE_DESIGN.md

包含：

- 概念模型。
- ER 图。
- 10 张关系模式。
- 每张表字段类型、主键、外键、唯一约束和 CHECK。
- 关系基数。
- 参照完整性和删除策略。
- 索引设计。
- 事务边界。
- 典型 SQL 查询及其业务含义。
- 关系代数概念到 SQL 查询的对应示例。
- 已知限制和设计权衡。

### docs/SECURITY_DESIGN.md

包含：

- 认证流程。
- 管理者 TOTP 流程。
- 密码策略。
- Session、Cookie、CSRF、CORS。
- 角色授权与数据范围。
- 越权和 IDOR 防护。
- SQL 注入防护。
- 登录限流。
- 审计日志。
- 密钥管理。
- 隐私与数据保留。

### docs/DECISIONS.md

每项重要设计修正记录：

- 日期。
- 问题描述。
- 原设计。
- 风险或缺陷。
- 修改后的方案。
- 修改理由。
- 优点。
- 缺点/代价。
- 受影响文件和数据库迁移。
- 测试与验证结果。
- 未解决事项。

如果没有发生设计修正，也要建立该文件并说明当前基线尚无修正，不得虚构记录。

---

## 13. Skills：Codex 必须使用的技能

本项目明确要求 Codex 使用 Skills，而不是只在提示词里口头说“注意设计”。

### 13.1 必需技能

1. **frontend-design**
   - 来源：anthropics/skills。
   - 用途：前端视觉方向、排版、配色、布局和设计差异化。
   - 在设计登录页、管理者、教师和学生页面之前必须调用。

2. **vercel-react-best-practices**
   - 来源：vercel-labs/agent-skills。
   - 用途：React 组件、状态管理、渲染性能、数据获取和 Bundle 优化。
   - 编写或重构 React 代码时必须调用。

3. **web-design-guidelines**
   - 来源：vercel-labs/agent-skills。
   - 用途：可访问性、表单、键盘操作、焦点、动画、响应式和 Web 界面审查。
   - 每一轮主要 UI 完成后必须调用审查。

4. **webapp-testing**
   - 来源：anthropics/skills。
   - 用途：使用 Playwright 对本地真实运行的 Web 应用进行浏览器验收。
   - 主要业务流程完成后必须调用，不能只写静态测试代码而不运行浏览器。

### 13.2 安装命令

Skills CLI 要求 Node.js 22.20 或更新版本。进入仓库根目录，在 PowerShell 中执行：

~~~powershell
npx skills add anthropics/skills --skill frontend-design -a codex -y
npx skills add vercel-labs/agent-skills --skill vercel-react-best-practices -a codex -y
npx skills add vercel-labs/agent-skills --skill web-design-guidelines -a codex -y
npx skills add anthropics/skills --skill webapp-testing -a codex -y
npx skills list
~~~

Skills 默认安装到当前项目，Codex 项目技能通常位于 .agents/skills。安装结果必须通过 npx skills list 和目录检查确认。

如果某个技能因为仓库目录名/技能元数据名称不匹配而无法安装，先使用 npx skills add <source> --list 查看实际技能名称，再按技能仓库中的真实目录路径安装。不得伪称安装成功。

技能来源：

- https://github.com/anthropics/skills/tree/main/skills/frontend-design
- https://github.com/vercel-labs/agent-skills/tree/main/skills/react-best-practices
- https://github.com/vercel-labs/agent-skills/tree/main/skills/web-design-guidelines
- https://github.com/anthropics/skills/tree/main/skills/webapp-testing

### 13.3 调用规则

Codex 在对应任务开始时必须显式调用技能，例如：

- $frontend-design
- $vercel-react-best-practices
- $web-design-guidelines
- $webapp-testing

技能文件必须先被读取。技能建议与本文件冲突时，以本项目明确的产品约束为准；但必须说明冲突并记录必要的调整。不能只在最终回复声称“使用了技能”，必须能够指出实际调用了哪个技能、用于哪项工作、得到哪些改进。

如果技能未安装或 Codex 当前环境不能调用技能：

1. 不得假装调用成功。
2. 先尝试按上面的命令安装。
3. 如果网络或权限导致安装失败，明确告诉用户缺少哪个技能。
4. 可以继续做不依赖该技能的工作，但必须把相应审查标记为未完成。

### 13.4 各技能的使用时机

| 阶段 | 必须使用的技能 | 工作 |
|---|---|---|
| 视觉方案 | frontend-design | 先做设计计划，再写界面 |
| React 开发 | vercel-react-best-practices | 组件、状态和性能检查 |
| UI 验收 | web-design-guidelines | 审查可访问性和界面规范 |
| 功能验收 | webapp-testing | 浏览器实际操作和截图 |

---

## 14. 测试与验收标准

### 14.1 后端测试

至少覆盖：

- 登录成功、密码错误、账号停用、锁定状态。
- 管理者 TOTP 缺失、错误和正确流程。
- 首次登录改密。
- 角色切换只允许切换到账号已有角色。
- 管理者可访问管理接口。
- 教师只能访问本人负责班级。
- 教师访问其他教师班级返回 403。
- 学生只能查看本人资料、班级教师、课程和成绩。
- 学生尝试查看其他学号必须失败。
- 学生/教师访问管理者接口必须失败。
- 事务失败回滚。
- 关键写操作生成审计日志。
- SQL 注入输入不会改变查询语义。
- 分页和排序白名单生效。

### 14.2 数据库集成测试

必须使用实际目标 MySQL 版本或明确记录兼容数据库差异。不要只用 H2 测试后就宣称 MySQL 约束全部通过。

至少测试：

- 所有表能由 Flyway 从空库创建。
- 三种角色能正确初始化。
- 所有 PK、FK、UNIQUE、CHECK 生效。
- SC 联合主键生效。
- NULL 成绩和 NULL 先修课程按设计工作。
- 非法成绩、非法年龄、非法学号/课程号被拒绝。
- 先修课程自引用被拒绝。
- 外键限制删除生效。
- 账号和业务档案创建事务回滚。
- 账号不能同时绑定 Student 和 Teacher 档案。

### 14.3 前端测试

至少测试：

- 登录、退出和登录失效。
- 管理者、教师、学生三种页面正确显示。
- 未授权菜单不展示，但更重要的是后端仍会拒绝未授权请求。
- 列表分页、搜索、筛选、重置。
- 新增、修改、删除确认。
- 成绩录入和清空。
- 表单错误和服务端错误提示。
- 空数据、加载、异常状态。
- 键盘导航、焦点状态和基本响应式布局。

### 14.4 浏览器验收

使用 webapp-testing 技能，按其 SKILL.md 要求操作 Playwright。对动态网页先启动服务，再等待页面加载完成、检查真实 DOM，然后执行用户操作。

至少保存以下真实验收截图：

- 登录页。
- 管理者总览。
- 学生管理列表。
- 课程管理或选课成绩页。
- 教师班级页。
- 学生个人课程成绩页。
- 越权请求被拒绝的验证证据（可用测试报告，不得暴露秘密）。

截图放入 docs/screenshots/ 或 README 引用的目录。截图不得包含真实个人信息、密码、密钥或浏览器敏感内容。

### 14.5 验收报告

每次主要开发阶段结束后，给出：

- 已完成事项。
- 实际运行的命令。
- 测试总数和通过/失败数。
- 未运行的测试。
- 已知问题。
- 设计修正记录。
- 后续工作。

不允许把“代码已生成”当作“功能已验收”。

---

## 15. 开发阶段与执行顺序

按以下阶段推进，避免一次生成大量互相矛盾的代码。

### 阶段 0：阅读与审查

- 阅读本文件。
- 检查仓库现状。
- 检查技能是否安装。
- 检查数据库设计是否有矛盾。
- 检查角色和数据权限是否能落实到后端。
- 输出设计审查结论。
- 对发现的问题先修订设计文档和 DECISIONS.md。

### 阶段 1：文档与数据库

- 建立 README.md。
- 建立 docs/PROJECT_SPEC.md。
- 建立 docs/DATABASE_DESIGN.md。
- 建立 docs/SECURITY_DESIGN.md。
- 建立 docs/DECISIONS.md。
- 编写 Flyway 初始迁移。
- 在实际 MySQL 上验证建表、约束、索引和初始化。
- 生成 ER 图。

### 阶段 2：后端基础

- 初始化 Spring Boot。
- 配置 MySQL、Flyway、JdbcTemplate。
- 建立统一 DTO、错误处理和参数校验。
- 实现账号、角色和登录。
- 实现 Session、CSRF、CORS 和限流。
- 实现管理员 TOTP 和首次初始化。
- 实现后端权限服务。
- 先写权限测试，再开放业务接口。

### 阶段 3：业务 API

- 管理者 CRUD。
- 教师只读查询。
- 学生只读查询。
- 选课和成绩事务。
- 审计日志。
- 分页、搜索和统计查询。
- 运行后端和数据库集成测试。

### 阶段 4：前端

- 先调用 frontend-design 形成视觉方案。
- 实现公共登录和账号流程。
- 实现管理者模式。
- 实现教师模式。
- 实现学生模式。
- 使用 vercel-react-best-practices 检查 React 实现。
- 保持 API、权限和前端路由一致。

### 阶段 5：界面与功能验收

- 调用 web-design-guidelines 检查并修复 UI。
- 调用 webapp-testing 使用真实浏览器测试。
- 完成角色权限矩阵测试。
- 完成数据库约束测试。
- 修复发现的问题并记录。

### 阶段 6：交付

- 完善 README。
- 检查 .gitignore。
- 检查敏感信息。
- 检查是否包含真实个人数据。
- 检查数据库迁移是否可复现。
- 检查新机器能否按照 README 完成环境配置。
- 汇总已完成、未完成和已知限制。
- 不要在未测试时声称项目已经完全完成。

---

## 16. Git 与公开仓库规范

- 默认分支为 main。
- 提交信息清楚说明修改内容。
- 不提交 node_modules、target、dist、日志、临时文件、数据库备份和本机配置。
- .gitignore 必须忽略 .env、.env.*（保留 .env.example）、application-local.yml、日志、构建目录和 IDE 临时文件。
- 不提交任何真实账号密码、API Key、GitHub Token、TOTP 密钥或加密密钥。
- 不提交真实学生和教师数据。
- 只提交虚构演示数据。
- 不提交课程课件、教材 PDF 和作业图片原件。
- 不把敏感配置写入前端 VITE_ 变量。
- 每次提交前检查 git diff 和 git status。
- 如果发现敏感文件已被 Git 跟踪，不能只在 .gitignore 添加规则；必须从跟踪列表中移除，并判断凭据是否需要撤销/轮换。
- 本仓库公开，任何提交都默认可能被任何人下载、复制和长期保存。

---

## 17. Codex 每次任务的工作方式

开始任务：

1. 读取本文件和相关 docs。
2. 检查当前 Git 状态，避免覆盖用户已有修改。
3. 检查相关 Skills 是否存在并按任务调用。
4. 检查实际代码，不要假设上一轮生成的代码一定正确。
5. 先列出本次任务计划和可能影响，再开始修改。

修改过程中：

1. 优先复用现有实现。
2. 不重复造轮子。
3. 不扩大无关功能。
4. 发现问题允许直接修复，但要同步测试和文档。
5. 不得为通过测试而删除有意义的断言或降低安全要求。
6. 不得通过硬编码测试账号、假数据或绕过权限来伪造成功。
7. 不得把尚未完成的功能伪装成可用按钮。
8. 不得在不说明的情况下改变数据库模式、API 或权限语义。

结束任务：

1. 列出修改文件。
2. 说明发现的问题及根因。
3. 说明具体修复。
4. 说明数据库/API/权限是否发生变化。
5. 列出实际运行的测试命令和结果。
6. 列出未运行的测试。
7. 更新 README 和相关 docs。
8. 更新 docs/DECISIONS.md。
9. 说明剩余风险和下一步。

---

## 18. 第一阶段完成定义

在开始大规模业务编码前，至少达到：

- [x] 已完整阅读本文件。
- [x] 已检查并安装/确认四个必需 Skills。
- [x] 已完成数据库关系模式审查。
- [x] 已明确 10 张表、字段、主键、外键、唯一约束和 CHECK。
- [x] 已完成 ER 图。
- [x] 已完成三种角色权限矩阵。
- [x] 已明确账号与 Student/Teacher 档案绑定规则。
- [x] 已明确 API 清单（计划，尚未开放）。
- [x] 已明确安全设计（未实现的行为不冒称已测试）。
- [x] 已建立 README 和 docs 四份设计文档。
- [x] 已记录所有发现的设计问题和修正。
- [x] 已审查当前远端文件与本地待交付源文件，未发现已知秘密模式；不构成绝对无秘密认证。
- [x] 已在实际 MySQL 9.1.0 上验证 Flyway 初始迁移。

完成第一阶段后，向用户提供清晰的审查报告。不要在设计存在重大矛盾时直接开始大规模生成代码。

---

## 19. 当前项目的最终验收目标

最终交付应满足：

1. 新机器可以根据 README 完成环境配置。
2. MySQL 空数据库可以通过 Flyway 初始化。
3. 首个管理员可以安全创建，并完成改密和 TOTP 绑定。
4. 管理者可以管理学生、教师、班级、课程、选课和成绩。
5. 教师只能查看本人负责班级的数据。
6. 学生只能查看本人数据。
7. 前端角色切换不能绕过后端授权。
8. 主键、外键、联合主键、唯一约束、CHECK 和事务均有实际测试。
9. 管理者关键操作有审计记录。
10. React 页面经过 Skills 审查和 Playwright 浏览器验收。
11. README 能准确区分已完成、未完成和已知限制。
12. GitHub 仓库不包含敏感信息、真实个人数据或不应公开的课程原件。

**总原则：数据库正确性优先于页面装饰；后端权限优先于前端隐藏；真实测试优先于口头承诺；设计修正必须留下记录；代码保持少而清晰。**

## 20. 2026-11-15 阶段0/1实绩与续接

完整审查与14项问题/决策见docs/PHASE1_REVIEW.md、docs/DECISIONS.md。已建立十表V1/V2、完整字段ER、规格/API、安全、视觉/React方案与可复跑工具；MySQL9.1.0+Java19+Flyway13.12.2+Connector9.1.0最终92项通过，Maven迁移info/validate/重复migrate通过。低权限迁移与运行拒绝测试、档案并发互斥、防环及最后管理员锁协议均有真实SQL证据，Service/HTTP尚未实现。

保留用户嵌套ouc-academic-system目录和依赖锁；原前端涉及文件有.local备份，最小修复后build/lint通过。独立设计预览16项、真实React工程占位7项Chromium检查通过，共9截图；这不是登录/CRUD/真实三角色业务验收。Windows上游helper孤儿问题已用项目包装器处理，旧技能文件未改写。文档/字段/ER/链接及配色一致性16项通过；当前源文件已做有限敏感扫描。

下一阶段从Boot基础、统一DTO/异常、身份状态机、隐藏输入管理员引导、MFA/CSRF/CORS/会话/限流与拒绝权限测试开始；不把阶段0/1完成当最终系统完成。阶段0/1开发结束时未commit/push、未修改现有MySQL91实例数据，保留所有失败与NOT_RUN边界。

### 20.1 本版本发布授权

用户随后明确授权提交并push本版本到qiqiqisi/ouc-academic-system的main。发布只包含当前阶段源码、设计文档、迁移、技能来源和真实预览证据；忽略.env、本地工具/数据库目录、原始日志和构建产物。合并保留远端已有规范提交，不强推或重写远端历史。发布前验证和提交范围见docs/PHASE1_REVIEW.md第10节；功能与数据库设计未因此改变。
