# 安全设计与实现

更新日期：2026-11-20。本文件描述本地课程演示的认证与授权实现，验收范围见 [实现与验收报告](IMPLEMENTATION_REVIEW.md)。

## 威胁与信任边界

公开仓库、浏览器及其 role/sno/classId 均不可信。唯一信任根是服务端Session所绑定的账号，再向数据库读取当前状态、角色和档案。Spring Security负责认证、CSRF、请求默认拒绝；Service负责当前角色和关系范围；Repository在SQL本身带范围条件，绝不先查询全量后在前端过滤。JdbcTemplate参数化值，排序列/方向按白名单映射，不动态接受表名。数据库运行账号不是root；测试root仅用于脚本自行初始化的独立临时实例。

## 认证状态机

匿名 → GET csrf → POST login。密码验证后只建受限Session（5分钟、最多10次MFA尝试且受IP/账号限流），不是完全授权的SecurityContext。若账号拥有ADMIN：已绑定者先验证MFA，再按需改密；未绑定且must_change_password者先改临时密码，再绑定TOTP并确认验证码；未绑定但非首次者只允许受控绑定流程。非管理员首次也必须改密。全部条件满足才生成完整身份、选择已授权active_role、旋转Session ID并刷新CSRF。ADMIN+STUDENT/TEACHER也必须执行管理员级认证，不能借低权限角色绕行。

受限Session只允许本人me（仅状态）、csrf、规定的改密/绑定/验证和logout，拒绝所有业务接口；绑定和受限改密不接受客户端accountId。重新登录、流程超时或连续失败销毁旧绑定材料。拥有ADMIN的账号以后每次登录均验证TOTP。新授ADMIN角色触发auth_version变化，使旧Session失效，重新强认证。

管理员通过本机 CLI 初始化，隐藏读取密码，用户名为可见输入，在ADMIN角色行锁下检查不存在任何ADMIN账号（含停用），创建哈希/强制改密/ADMIN角色并审计；重复调用失败，不覆盖账号。交互模式从终端输入，本地脚本使用当前进程的短期环境变量传给独立 CLI 进程。最后ACTIVE ADMIN不可停用/撤权；所有角色与启停写事务先取得同一ADMIN锚锁，再以当前读计数和核对，避免两个管理者同时停用各自造成归零。一期没有验证器找回界面或恢复码，需保留已绑定的验证器。

## 密码及秘密

学生/教师15–128 Unicode码点，任何含ADMIN角色账号16–128码点；不trim或截断密码，不强制字符类别；服务端限制请求大小并拒绝本地弱密码表，不能宣称覆盖全部泄露密码。Argon2id基线m=19456 KiB/t=2/p=1、随机salt、格式化编码含参数；每次密码变更重新salt。最多4个并行哈希工作，避免任意并发耗尽内存。目标机的耗时分布与负载测试尚未完成。前端仅在密码控件及当前请求短暂持有值，请求结束清空，不入全局认证Context、存储或日志。

APP_ENCRYPTION_KEY为Base64编码随机32字节，AES-256-GCM独立于密码哈希。密文封装含版本、随机nonce、ciphertext、tag，以account_id作AAD；主密钥丢失意味着TOTP密文不可恢复。密钥轮换需保留旧版本解密能力，逐条重加密并验证后再停旧钥，不能直接覆盖环境变量导致全员锁出。阶段1没有真实密钥或密文，测试只是不可认证的随机标记。

TOTP使用20字节安全随机secret、6位、30秒、HMAC-SHA1兼容常见认证器，issuer明确“OUC课程演示”。当前±1步容差；匹配步数必须大于账号totp_last_used_step，锁定账号后原子消费，确保两个并发请求只能一个成功。绑定确认同时启用、存密文并消费确认码的步数，避免确认码立即用于另一登录。应监测Windows时钟同步；不得记录验证码、otpauthURI、二维码、secret或请求正文。绑定返回Cache-Control:no-store，页面隐藏离开即清空。

## Session、CSRF 与 CORS

单实例服务端内存Session，无JWT/localStorage认证。Cookie HttpOnly，Path=/，不设置Domain，SameSite=Lax；生产HTTPS+Secure，开发仅localhost HTTP允许Secure=false（配置对非回环HTTP启动应失败）。空闲30分钟、绝对8小时；登出使服务端Session失效并删除Cookie。认证、提权和角色切换旋转Session ID，避免会话固定攻击；若Spring版本默认行为与设计不同须补测试。

使用HttpSessionCsrfTokenRepository，GET /api/auth/csrf主动解析/生成token并返回token与headerName；fetch credentials=include，每个POST/PUT/PATCH/DELETE含登录/logout都发X-CSRF-TOKEN。token在内存保存，登录/退出/旋转后重新获取；缺失/错误返回403 CSRF_INVALID。不将CSRF读Cookie与HttpOnly会话Cookie混淆，不关闭CSRF来解决开发错误。参考[Spring Security CSRF文档](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)。

开发浏览器统一localhost:5173，经Vite代理/api到localhost:8080；不能混用127.0.0.1与localhost。明确跨源时只允许FRONTEND_ORIGIN单个准确源，allowCredentials=true、方法和请求头白名单；OPTIONS预检允许但不执行业务。生产同源优先，禁止*、反射任意Origin以及将CORS当授权。跨站第三方Cookie方案不在一期默认部署范围。认证和个人API均no-store，CSP默认self，frame-ancestors none、nosniff、Referrer-Policy同源策略，HTTPS生产HSTS；不在开发HTTP误启用长期HSTS。

## 授权和会话撤销

每个受保护请求核对status=ACTIVE、auth_version、当前角色仍被授予、真实同类档案存在；不把sys_account.profile_kind本身当实际档案。角色切换写入服务端active_role（单值），不能把所有角色一起注入本次权限。密码、角色、状态、档案绑定、TOTP重置/确认更新auth_version；其他Session下一请求401，本Session经合法流程重新建立。写操作事务内再锁定当前账号并复核，避免停用检查后仍提交；已返回的响应不可能追回。

教师从 Session 账号定位本人的 teacher，再用 offering_teacher 限定教学班。同课程的其他教学班也会在读写时被拒绝。学生从 Session 推导学号、申请归属及当前班级。排名只返回本人分数、名次和参评人数。管理者需当前 ADMIN 和完整 MFA。应用账号访问 V4–V6 活动表，已撤销对 V3 及更旧的快照表的授权。成功审核和审计与业务事务共同提交，失败独立记录。

个人照片接受不超过 1 MB 的 JPEG 或 PNG，解码前检查格式和边长，转码为最长边 512 像素的 JPEG，丢弃源文件及元数据。照片通过会话受控接口读取，响应禁止缓存。待审照片仅管理员可读取，审核结束后清除提案照片。档案提交者从会话和实际档案绑定推导，审核确认绑定和基础资料未变化。申报快照以及资料修改意见只给本人或有权管理的管理员。

## 限流与审计

5次密码/MFA失败锁账号15分钟；使用账号行锁原子递增，完整认证成功才清零。IP登录20次/5分钟，MFA/绑定10次/5分钟，列表120次/分钟，每页最多100；429带Retry-After，不重置正在进行的锁。未知账号做等成本假Argon2校验并统一错误信息；API不区分账号不存在/密码错/停用，响应耗时与锁定拒绝应实测防枚举。IP内存容器最多10000项、按窗口淘汰；不要无界存储攻击者构造的用户名。只信明确反向代理转发头，否则取socket来源。单实例重启清空IP限制是已知限制，账号锁持久化不清空。

审计白名单字段：actorAccountId、操作名、目标类型/内部ID、结果、变更字段名和错误码；不复制任意DTO，不记录姓名/成绩明细、密码、哈希、秘密、Cookie、SessionID、认证头或完整URL。成功业务审计同事务；失败回滚后REQUIRES_NEW独立写入，审计不可用时拒绝关键写并向脱敏运维渠道告警。匿名失败actor为空，不记录原始未知用户名。重复安全事件限速聚合，防止日志放大。

默认client_ip不写数据库，限流IP仅驻留短窗口内存；未来审计IP须配置并30日去标识，合成审计90日由维护账号分批清理。运行账号审计仅SELECT/INSERT，sys_account无DELETE；sys_role为SELECT加UPDATE(description)列级授权，以满足MySQL9.1的FOR UPDATE权限条件，角色编码/名称/主键与增删仍拒绝，未开放描述编辑API。其余领域最小CRUD，Flyway DDL身份不交给运行服务。此授权例外与拒绝用例已在真实MySQL复验，不把它写成“整表只读”。

## 验证边界

数据库阶段测试覆盖 CHECK、FK、档案互斥和并发协议。Java 服务及对应的浏览器和 HTTP 拒绝场景在 [实现与验收报告](IMPLEMENTATION_REVIEW.md) 中逐项列出。
