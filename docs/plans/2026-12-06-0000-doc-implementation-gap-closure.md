# 文档与实现差距补齐计划

## 状态

已关闭（2026-12-06 用户复核）。除 B3、B6、C4、D3 外已实施并验证；这四项不在本计划内关闭，用户同日决定都暂不实现，理由记在 backlog 对应的工作项里。

## 人工确认

2026-12-06 用户指示：

1. Runtime 限流器补测试覆盖。
2. 审查记录 `docs/audits/2026-12-05-0003-agent-text-audit.md` 第 8 节列出的文档与实现差距，逐项补齐实现。
3. 消融实验产出的代码合并。
4. 消融也要覆盖 owner doc。

这些指示就是条目涉及的保护区的动手前确认：审批、签名与发布；Runtime 生产执行；Arthas 诊断命令；审计可靠性与脱敏；认证与授权；密钥管理与加解密；外部 HTTP 集成；部署与环境行为。本计划先于实现写定，实现细节在各条目的“实施记录”里追加。

## 原则

- 文档写了而代码没做的，补实现。不把文档改成迁就现状。
- 每个条目要有测试。owner doc 里已有的需求陈述就是依据，实现后只更新状态，不放宽措辞。
- 已经激活的发布包不能因为新增校验而静默失效：加载时的校验失败走既有的 `PACKAGE_REJECTED` 关键审计。
- 文档没有给出可验收口径、属于新产品决定的条目，做最小且默认安全的实现，并在这里写明范围；做不了的标“待产品决定”，不记为完成。

## 条目

| 编号 | 差距 | 依据 | 状态 |
|---|---|---|---|
| A1 | 发布历史落库 | `release-and-runtime.md` | 已实施 |
| A2 | Console 限流：SPA 静态链不计流，429 是 UTF-8 JSON | `module-boundaries.md` | 已实施 |
| A3 | Runtime 限流器的测试覆盖，429 是 UTF-8 JSON | `module-boundaries.md` | 已实施 |
| A4 | Runtime 加载时校验 `runtimeVersion` 兼容性 | `release-and-runtime.md` 的拒绝规则 | 已实施（切片 46） |
| A5 | Runtime 加载时校验脚本状态与风险策略 | 同上 | 已实施（切片 46，按审批凭据与风险等级枚举） |
| A6 | 拒绝缺少资源权限元数据的发布包 | 同上 | 已实施（切片 46） |
| A7 | HTTP 目标权限纳入已签名元数据 | `flow-overview.md` | 已实施（切片 46，包级 targetId 清单） |
| A8 | 回滚是一次已签名发布动作（回滚端点） | `release-and-runtime.md`、`flow-overview.md` | 已实施（切片 52） |
| B1 | 诊断命令执行写审计 | `diagnosis-design.md`、Arthas 需求 | 已实施（切片 42） |
| B2 | 诊断审计查询，权限码 `diagnosis:audit:read` | 同上 | 已实施（切片 42） |
| B3 | 风险分级控制：MEDIUM 限频，HIGH 需审批，CRITICAL 多人审批、默认拒绝；权限码 `diagnosis:command:approve` | `diagnosis-design.md` | 暂不实现（2026-12-06 用户决定） |
| B4 | 诊断输出脱敏：堆栈里的类名、包名可配置遮蔽 | `diagnosis-design.md` | 已实施（切片 45） |
| B5 | 会话超时自动关闭（默认 30 分钟） | Arthas 需求 | 已实施（切片 42）；“会话结束后输出归档”依赖诊断持久化，未做 |
| B6 | 诊断报告生成与导出，命令模板版本管理 | Arthas 需求 | 暂缓（2026-12-06 用户决定）：验收标准没有覆盖，导出格式未定，依赖诊断持久化 |
| C1 | 脱敏：医保卡号、就诊卡号、患者姓名、地址 | `security-and-governance.md` | 已实施（切片 45） |
| C2 | 查询执行审计补调用方、请求 IP、内容 hash | 第一阶段需求 | 已实施（切片 45，动态查询） |
| C3 | 审计导出 | `audit` 模块职责、Arthas 需求 | 已实施（切片 47，CSV；PDF/HTML 待格式决定） |
| C4 | 审计留存管理 | `roles-and-permissions.md`、Arthas 需求“保留 180 天” | 不做自动删除（2026-12-06 用户决定）：容量成为问题时只做归档 |
| D1 | 资源级权限（`@ResourcePermission`）落地 | `roles-and-permissions.md`、`security-and-governance.md` | 已实施（切片 51，数据源按项目隔离） |
| D2 | 项目、环境管理 API | `roles-and-permissions.md`、`app-overview.md`、`domain-glossary.md` | 已实施（切片 43，不含成员管理和删除） |
| D3 | SQL Guard 策略管理 | `roles-and-permissions.md` | 不做（2026-12-06 用户决定）：运行时可改策略等于放开一个高危及面 |
| E1 | Runtime 容器不再持有签名私钥 | ADR 0001、`domain-glossary.md` | 已实施（切片 44） |
| E2 | 防重放 helper | `magicops-crypto` 的 `package-info.java` | 已实施（切片 49，接口适配场景） |
| E3 | RSA | `security-and-governance.md` | 已实施（切片 50，RSA-OAEP） |
| F1 | `HttpClientService` 的重试与熔断 | `magicops-http` 的 `package-info.java` | 已实施（切片 48） |

第二轮消融（`docs/plans/2026-12-06-0001-owner-doc-ablation.md`）用 B1、B2、B5 和 E1 做任务：它们的关键取值（权限码与角色、缺省超时、Runtime 只持公钥）只写在第一轮没有覆盖到的 owner doc 里。本计划里的实现同时作为消融的参考解。D2 的依据文档里没有只能从文档得到的取值（权限码和角色都在迁移脚本里），消融区分不出文档的作用，所以直接实现，不作为消融任务。

## 实施记录

### 切片 41：A1、A2、A3（2026-12-06）

来源与取舍：

- A1 以消融运行 r-1b4a 的产出为底稿（`PublishHistoryService`，字段取自已签名 manifest，带桩 Runtime 的集成测试，前端发布历史页改为真实字段）。失败路径借鉴 r-1e93：推送失败时记 `FAILED`，落库异常只记日志，发布接口仍返回 502；推送成功后的记录落库失败则抛出，因为包已在 Runtime 生效，静默丢记录会让历史页与实际不符。E2E 第 8c 步取自 r-1e93。
- A2 取自 r-70c4：SPA 静态链的路径提成 `SecurityConfig.SPA_STATIC_CHAIN_PATTERNS`，放行链和限流器共用一份定义，用同一套 Ant 匹配，避免两处漂移。
- A3：Runtime 限流器补单测（取自 r-ed4a）和走真实过滤链的集成测试，并把 429 响应改为 UTF-8。只补测试而不改字符集，测试就会把缺陷固定下来。

没有做的：

- Runtime 限流器在 Spring Security 之后执行，未认证请求得到 401 而不计入限流（切片 35 的既有问题），本次没有动。

验证：

- `make test`：360 例，0 失败（新增 22 例）。
- `make frontend-build`：两个前端类型检查并构建通过。
- `make e2e`：17 步全部通过。

### 切片 42：B1、B2、B5（2026-12-06）

来源与取舍：

- 两条执行通道此前都没有审计，而诊断前端走的是 WebSocket。把校验、脱敏、下发和审计收进 `DiagnosisCommandExecutor`，REST 与 WebSocket 共用一条路径，避免只给 REST 补上审计而 WebSocket 仍然不留痕。
- 审计内容按 Arthas 需求的五项：命令（模板名与解析后的完整命令）、参数、输出摘要、操作人、时间。输出摘要只记脱敏后输出的字符数和 SHA-256，不落输出原文：Arthas 输出可能带患者对象，审计脱敏按 key 名称和号码模式处理，挡不住正文里的内容。
- 执行审计是关键审计，写入失败抛出异常，接口不返回输出。审计在命令下发之后写入，与修复执行审计的既有做法一致；写入失败时命令已经执行，只是输出不返回。改成“先落审计信封再下发”需要新增事件类型，留待人工决定。
- 操作人取登录身份。会话的 `operatorId` 原先取自请求体，可以伪造；改为登录用户名 `operator`，命令只能在本人的会话里执行。设计文档字段表里的“操作人用户 ID”因此改为用户名：诊断模块不依赖 Console 的用户表，拿不到数字 ID，审计的 operator 列在全仓库都是用户名。
- 顺带收紧两处，都是加严。WebSocket 握手原先不校验权限，任何登录用户都能连入执行命令；现在按 REST 相同的权限码 `diagnosis:session:create` 校验，“有 HTTP session 就放行”的回退分支删除。REST 通道的输出原先不脱敏，现在与 WebSocket 一样逐帧脱敏。
- 诊断审计只对安全审计员和平台管理员开放。运维、开发、观察者都持有 `audit:read`，所以通用审计接口的列表、时间范围、关键审计三个入口对没有 `diagnosis:audit:read` 的角色排除 `DIAGNOSIS_` 事件，按事件和按实体查询遇到诊断事件返回 403。不做这一步，这个权限码只是多了一个入口，并没有挡住数据。
- B5：`SessionManager` 原有 `cleanupExpiredSessions()` 但没有调用方。现在由定时任务每 60 秒清理；执行命令前也按同一口径判定超时，超时会话就地置为 `TIMEOUT`。Console 此前没有启用调度，新增 `DiagnosisSchedulingConfig`，目前只影响这一个任务。创建会话接口接受可选的 `timeoutMinutes`（0 到 1440，缺省 30）。

没有做的：

- “会话结束后输出归档”和诊断持久化（`diagnosis_sessions`、`command_executions` 表）仍未实现，会话仍在内存里。backlog 的“Arthas 真实 Tunnel 联调与诊断持久化”不变。
- 同一目标已有活跃会话时，创建会话返回 500（`IllegalStateException` 没有对应的处理），是既有问题，本次没有动。
- 诊断前端没有新增审计页面。安全审计员可以在 Console 的审计页看到诊断事件。

验证：

- `make test`：445 例，0 失败，0 错误（切片 42 新增 59 例：诊断模块 47 例，Console 12 例）。
- 真实容器握手验证（`DiagnosisWebSocketHandshakeTest`，Tomcat + 标准 WebSocket 客户端）：管理员能握手并经 WebSocket 执行命令且写审计；开发人员和未认证请求握手被拒；连不进他人的会话。
- 消融隐藏探测（任务 3）对本实现 5 项全通过，对基线 5 项全失败。

### 切片 43：D2（2026-12-06）

来源与取舍：

- 范围是项目的创建、查询、修改，以及挂在项目下的环境的创建、查询、修改。全部入口要求 `project:manage`（平台管理员、项目管理员）。读取与写入用同一个权限，因为环境地址属于内网拓扑信息。
- 项目编码和环境名称创建后不可修改：发布包 manifest、数据源和 HTTP 目标按编码或 ID 引用。两者只接受小写字母、数字和连字符，环境类型固定为 development、staging、production，Runtime 地址只接受不含凭据、路径、查询串的 http/https 主机根地址。不提供删除，用停用代替。
- 参数不合法返回 400、重复返回 409、不存在返回 404。数据源和 HTTP 目标接口把校验失败也返回成 404，是既有问题，本次没有动。

没有做的：

- 项目成员管理：`project_members` 表存在，没有实体和接口。
- 发布流程仍然使用全局的 `magicops.runtime.url`，环境里配置的 `runtimeUrl` 没有接入发布；发布请求里的 `environment` 仍是自由字符串，不校验。这会改变发布行为，属于新的产品决定。
- 项目和环境配置的变更没有写审计，与数据源、HTTP 目标管理的现状一致。

验证：

- `make test`：445 例，0 失败，0 错误（切片 43 新增 19 例：服务规则 15 例，接口集成 4 例）。

### 切片 44：E1（2026-12-06）

来源与取舍：

- `KeyProvider` 新增仅验签装配：环境变量模式只提供公钥时，`getPrivateKey()` 抛出异常，不回退到临时密钥或 KeyStore。`magicops.sign.require-private-key` 缺省为 true，Console 的行为不变（生产等价配置下缺私钥启动失败）；Runtime 配置为 false。
- `docker-compose.yml` 的 runtime 服务不再接收 `MAGICOPS_PRIVATE_KEY`。`make lint` 新增检查：runtime 服务出现私钥变量即失败，console 服务必须同时有私钥和公钥。把私钥加回去时 `make lint` 失败，已反向验证。
- 没有做的：KeyStore 模式下 Runtime 仍会从 KeyStore 读到私钥，只是 `keystore.path` 配置了才走。Runtime 的部署不应配置 KeyStore，这一条没有加检查。

验证：

- `make test`：445 例，0 失败，0 错误（切片 44 新增 7 例：签名模块 5 例，Runtime 2 例）。
- 消融隐藏探测（任务 4）对本实现 3 项全通过，对基线 F1、F3 失败。

### 切片 45：C1、B4、C2（2026-12-06）

来源与取舍：

- 脱敏规则收成一份。审计、Runtime 响应、脚本脱敏函数和诊断输出原来各写一套正则，`security-and-governance.md`“至少脱敏”里的患者身份四类（医保卡号、就诊卡号、患者姓名、地址）一处都没有。现在统一到 `magicops-core` 的 `SensitiveDataMasker`：凭据和患者身份按字段名整值遮蔽（字段名归一化，忽略大小写、下划线和连字符；地址按驼峰切词判断，`ipAddress`、`apiAddress` 这类网络地址不误伤），身份证号、手机号、连接串密码和 `token=...` 一类凭据按文本模式遮蔽。不带字段名的姓名和地址在自由文本里无法可靠识别，文档里写明不在遮蔽范围，调用方不要把这类原文写进审计。
- key=value 凭据的遮蔽终止符补了 `&`：URL 查询串里 `password=x&ssl=true` 原来会把后面的参数一起吞掉。
- B4：诊断输出的类名、包名遮蔽可配置（`magicops.diagnosis.masking.class-patterns`，逗号分隔的正则）；没有配置时不遮蔽，配置的正则不合法时启动失败。
- C2：`QueryExecutionService` 的执行审计补 `caller`（当前请求的认证名，Basic 用户就是调用系统标识）、`requestIp` 和 `contentHash`（SQL 的规范化 hash，与包内脚本 hash 同一算法）。审计的 operator 从发布人改为调用方，取不到时回退发布人——发布人是包的签名申请人，不是每一次调用的调用方。非 HTTP 调用（定时任务、测试）没有这些信息，不留空字段。
- 修复、HTTP 适配和诊断的审计不在本条目范围：C2 的依据是第一阶段需求第 49 行，写的是“查询执行记录”。

没有做的：

- 自由文本里的患者姓名、地址不可识别，未遮蔽（已知限制，写进了 `SensitiveDataMasker` 的 javadoc）。
- 修复与 HTTP 适配执行审计没有加调用方和请求 IP，字段口径等人工决定后一并处理。

验证：

- `make test`：470 例，0 失败，0 错误（本切片新增 25 例：core 12、audit 1、diagnosis 6、runtime 6）。

### 切片 46：A4、A5、A6、A7（2026-12-06）

来源与取舍：

- 三项校验放在验签之后执行：它们约束的是“签名者声明了什么”，不承担防篡改职责；hash 校验失败先拒绝，错误信息不混淆。
- A4：manifest 的 `runtimeVersion` 的 major 段与本 Runtime 的 major（环境变量 `MAGICOPS_RUNTIME_VERSION`，缺省 0）不一致即拒绝；缺失或不是合法版本号也拒绝。
- A5：manifest 的脚本条目不带生命周期状态（状态是 Console 侧字段），已签名 metadata 里的 `approvals` 凭据（每个脚本 APPROVED 决定的不可伪造凭据）就是“允许发布状态”的载体。这里 fail-closed：每个脚本都要有 APPROVED 凭据，风险等级必须是四个枚举值之一。发布链路里 Console 已经拒绝非 APPROVED 脚本打包（`PackageBuildService` 切片 39 之前的既有行为），Runtime 侧补上的是对凭据缺失的拒绝。
- A6：签名 metadata 必须带齐 `datasourcePermissions`、`httpTargetPermissions`、`keyRefPermissions` 三类声明，缺失即拒绝，与切片 38 的数据源权限 fail-closed 同一口径。
- A7：`httpTargetPermissions` 从固定空列表改为按项目下启用目标的 targetId 清单（`scopes=adapter`）。只声明“可调哪些目标”，不含 URL：Runtime 调用时仍经 Registry 的 allowlist 两层校验。脚本版本目前没有逐脚本的目标声明字段，逐脚本授权等需求补齐后收紧。
- 已激活的包不因新增校验静默失效：重载验签失败走既有的 `PACKAGE_REJECTED` 关键审计。

验证：

- `make test`：484 例，0 失败（`PackageVerificationServiceTest` 新增 4 例；三个既有验证测试夹具补齐三类权限与审批凭据）。

### 切片 47：C3（2026-12-06）

来源与取舍：

- 导出格式选 CSV（UTF-8）：审计记录已经是表格形态，CSV 对人工复核和二次分析都够用，不引入新的渲染依赖。Arthas 需求里写的是“报告可导出为 PDF/HTML”，那是诊断报告（会话摘要 + 命令历史 + 关键发现）的导出，不是审计记录导出，两者分开；诊断报告依赖诊断持久化（B6，2026-12-06 用户决定暂缓）。
- 权限用既有权限码 `audit:export`（安全审计员、审批人员、平台管理员持有），不新加权限。诊断审计的隔离口径与查询一致：没有 `diagnosis:audit:read` 的导出者拿不到诊断审计。
- 单次导出限 10 万行：导出是人工复核通道，不是数据备份通道。按时间范围导出，字段全部转义（引号包裹、内部引号翻倍）。
- 诊断报告导出（PDF/HTML）没有做：验收标准只写了格式方向，且依赖 B6。

验证：

- `make test`：495 例，0 失败（本切片新增 3 例：审计员导出含诊断审计且 CSV 合法、`audit:export` 之外的 403、无诊断权限的导出不含诊断记录）。

### 切片 48：F1（2026-12-06）

来源与取舍：

- 重试只对幂等方法（GET/PUT/DELETE）和 5xx/IO 异常，POST 一次也不重试；指数退避 250ms 起翻倍，重试次数默认 2、可按目标配置（`HttpTarget.retry.attempts`，上限 10）。4xx 不重试。
- 熔断按目标：连续 5 次失败打开（含 5xx 与 IO 异常），打开期间直接拒绝、不发请求，30 秒后半开放行一个试探请求。成功即闭合。
- 退避等待抽成可注入的 sleeper，测试里记录等待序列而不真实睡眠。

没有做的：

- 熔断阈值和冷却时间暂不可配置（写死 5 次/30 秒），配置化的验收标准没有出处。

验证：

- `make test`：495 例，0 失败（`HttpClientRetryCircuitTest` 6 例，HttpServer 桩 + 注入 sleeper）。

### 切片 49：E2（2026-12-06）

来源与取舍：

- `ReplayProtectionService`：时间戳 + nonce + HMAC 三件套，凭据生成和校验各一个入口。时间窗口默认 ±5 分钟；nonce 按密钥隔离一次性使用，过期即清理（窗口外的 nonce 会先被时间戳拒绝，无需永久保存）。
- 只做了 helper，没有接进任何入口：package-info 只写了“防重放”这一职责，哪个入口要启用（接口适配的入站调用、Console 推送）属于产品决定，接的时候要求密钥分发先就位。

验证：

- `make test`：495 例，0 失败（本切片新增 7 例）。

### 切片 50：E3（2026-12-06）

来源与取舍：

- `RsaCryptoService`：RSA-OAEP（SHA-256）加解密，密钥 Base64 PKCS8/X509 注册，公钥私钥可分开注册。OAEP 是当前唯一推荐的填充，明文长度受密钥位数限制（2048 位约 190 字节），大报文仍走 AES-GCM——RSA 在接口适配里用于小数据保护（如交换对称密钥），这与 `security-and-governance.md`“第一阶段加解密支持围绕接口适配需求”的定位一致。
- 密钥与签名密钥分开注册：用途不同（签名密钥不用于加密是密钥管理的基本规则），keyId 体系独立。

验证：

- `make test`：495 例，0 失败（本切片新增 5 例）。

### 切片 51：D1（2026-12-06）

来源与取舍：

- `@ResourcePermission` 与 `ResourcePermissionService` 自切片 6 就存在，但没有任何业务方法使用。落地选“数据源按项目隔离”这个最小场景：`GET /api/datasources?projectId=` 要求调用者对该项目持有资源级授权，或角色回退（PLATFORM_ADMIN 全放行）。
- 没有具体资源的查询（不传 `projectId`）不做资源级拦截，按全局权限走——资源级权限用于“收窄”，不是新的门。
- 拒绝写 `ACCESS_DENIED` 安全审计：资源类型、资源 ID、所要求的权限码和操作人。审计失败不阻断拒绝本身。
- 脚本级、数据源级的资源授权尚未铺开：先落一个接口做闭环，其余接口在各自条目推进时加注解。

验证：

- `make test`：499 例，0 失败（`ResourcePermissionIntegrationTest` 4 例：授权项目可操作、未授权项目 403、管理员放行、拒绝写审计）。

### 切片 52：A8（2026-12-06）

来源与取舍：

- Runtime `POST /api/packages/rollback`（受共享密钥保护）：停用当前包，把上一个 INACTIVE 的已签名包重新走 `verifyAndActivate`——验签、版本兼容、审批凭据、资源权限元数据全部重新校验。回滚不是从磁盘捡回旧文件。
- Console `POST /api/scripts/rollback`（权限 `script:rollback`，审批人员持有）：只推送指令、写审计和返回结果，不落本地状态；下线（deactivate）与回滚是两个不同的受控动作。
- 上一个包的判定：INACTIVE 里激活时间最近且版本与当前不同。找不到可回滚的包返回 409，不静默。
- 回滚成功写 `PACKAGE_ROLLBACK` 关键审计（fromVersion、toVersion、reason）；验签拒绝写 `PACKAGE_REJECTED`（stage=rollback）。

验证：

- `make test`：503 例，0 失败（`PackageRollbackTest` 4 例：回滚到上一包并写审计、无激活包返回 null、只有一包写拒绝审计、被篡改的包回滚被验签拦住且当前包保持激活）。`make e2e` 追加回滚步骤（重新发布新版本→回滚→执行恢复），20 步全部通过。
