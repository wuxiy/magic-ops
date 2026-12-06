# 已知良好基线

> 历史记录：截至 2026-12-06 的快照，之后不再更新。当前的验证结果以 `make test`、`make e2e` 的实际输出和 `docs/logs/` 的日记为准；“待验证”一节的事项如需继续跟踪，在 `docs/backlog/README.md` 里立项。

## 当前基线

截至 2026-08-09 复核的已知良好状态：

**第一阶段（切片 0-5）**：项目脚手架、脚本生命周期、签名验签、动态查询、数据修复、HTTP 适配、E2E 10 步闭环。

**第二阶段（切片 6-11）**：元数据持久化（Flyway V1-V6，19 张表）、用户管理与 BCrypt 认证、RBAC 7 角色 17 权限、审计 PostgreSQL 持久化与脱敏、密钥管理 JKS + SM4 国密、Docker Compose 部署配置。

**第三阶段（切片 12-15）**：Docker 生产配置、资源级权限 @ResourcePermission + AOP、Runtime 拦截器流水线（TraceId + 限流 + 响应脱敏）、密钥轮换服务。

**第三阶段（切片 17）**：文档全量同步、Arthas 诊断中心需求与架构设计、magicops-diagnosis 模块骨架。

**第五阶段（切片 30-35）**：SQL Guard 解析器化与数据修复事务化强制、身份与追责、密钥与凭据固化、Runtime 闭环（激活包持久化与启动重载、Runtime 审计持久化、HttpTarget 从 DB 同步、发布下线端点）、执行语义对齐（脚本引用模式，拒绝裸 SQL/裸目标调用）、可观测（actuator+Prometheus+结构化日志+Console 限流/traceId）+ CI；业务数据源管理 API + Runtime 数据源同步（只读灰度前置）；只读灰度本体（发布包声明目标数据源 + Query/Repair 按声明路由）。

**切片 39（2026-12-05）**：Console 侧发布与下线写入 `PACKAGE_SIGNED`、`PACKAGE_PUSHED`、`PACKAGE_DEACTIVATED` 关键审计；发布不存在的脚本返回 404；两个前端 `npm audit` 清零。

**切片 40（2026-12-05）**：`prod` 下 `DB_PASSWORD`（Console、Runtime）和 `RUNTIME_PASSWORD` 缺失时在连接数据库之前启动失败；CI 增加 gitleaks 密钥扫描（已在 GitHub Actions 上运行通过）。

**测试**：335 个单元测试全部通过（2026-12-05 切片 40 复核）。

## 最近完整验证

2026-12-05：切片 39 测试偶发失败修复，工作流首次在 GitHub Actions 上运行

- PR #1（切片 39、切片 40、文档）在 GitHub Actions 上：`build-test` 335 例通过；`secret-scan` 通过，日志确认加载了 `.gitleaks.toml`、扫描了 3 个提交、0 告警。以快进方式合并到 `main`（`e6f28563`）。
- 合并后 `main` 上的一次运行：`secret-scan` 通过，`build-test` 失败于 `PublishAuditTest.deactivateAcceptedByRuntime_recordsOperatorAndReason`。原因是该用例用 `System.nanoTime()` 生成下线原因，值为 11 位数字时被审计脱敏当作手机号打码，按原值查不到记录。本地把值换成 11 位数后得到相同的失败。
- 修复（唯一原因改为类内自增序号）后：`PublishAuditTest` 连跑 8 次通过，`mvn -o install` 335 例通过（0 失败，12 模块全绿）。修复提交合并后 `main` 上的 CI 结果以 GitHub 为准。

2026-12-05：切片 40 生产凭据必填校验与 CI 密钥扫描

- `mvn -o install`：335 例通过（0 失败，12 模块全绿），较切片 39 基线 315 新增 20 例（`ProdRequiredSecretsTest`：Console 9 例、Runtime 11 例）。
- 真实 JAR、`prod` profile、一次性 PostgreSQL 17：`DB_PASSWORD` 或 `RUNTIME_PASSWORD` 缺失时 Console、Runtime 均在连接数据库之前退出（退出码 1，消息指明变量名）；变量齐全时正常启动；Runtime 对仓库中公开的 `?…` 字符串返回 401。
- 修改前对照：Console 不设 `DB_PASSWORD` 可用内置默认密码启动；Runtime 不设 `RUNTIME_PASSWORD` 时以公开字符串作密码返回 200。
- H2 E2E 闭环 16 步全部通过。
- `docker compose config`：占位值通过；用空的 `--env-file` 且不提供 `DB_PASSWORD` 时三处均报必填错误。未执行 Docker Compose 启动和 Docker E2E（本机 Docker 守护进程未运行）。
- gitleaks 8.30.1：待提交内容 0 告警；5 个未登记凭据负例全部报出；模拟单次提交包含全部改动时 0 告警，多提交 push 中的凭据被报出，只删除凭据的提交不误报。
- CI 工作流通过 actionlint 1.7.12 检查，随后在 PR #1 上实际运行：`build-test` 和 `secret-scan` 均通过（见上一条）。

2026-12-05：切片 39 Console 发布与下线审计、发布接口错误码、前端依赖

- `mvn test`：315 例通过（0 失败，12 模块全绿），较切片 38 基线 306 新增 9 例（`PublishAuditTest` 6 例、`ScriptControllerPublishTest` 3 例）。
- H2 E2E 闭环 16 步全部通过（新增发布审计断言、下线、下线审计、下线后拒绝执行）。
- 发布不存在的脚本返回 404；README“走通一次发布链路”的命令照抄重跑，输出不变。
- Console 审计新增 `PACKAGE_SIGNED`、`PACKAGE_PUSHED`、`PACKAGE_DEACTIVATED`，均为关键审计。
- 两个前端 `npm audit` 为 0（`vue-tsc` 升至 3.3.14，vite 6.4.6，vue 3.5.47，axios 1.22.0）；`npm ci && npm run build` 通过。
- 无头 Chrome 实测控制台五个页面、Portal 和诊断中心：登录、路由、表格加载正常，无控制台报错。
- 未执行：Docker Compose 启动和 Docker E2E（本机 Docker 守护进程未运行）。

2026-12-05：README 审核复核（纯文档变更后的重跑）

- `mvn test`：306 例通过（0 失败，12 模块全绿），与切片 38 基线一致。
- 前端：两个 Vue 工程各执行 `npm ci && npm run build` 通过；`mvn package -DskipTests` 通过，Portal、管理控制台、诊断中心三个入口均进入 Console JAR。
- H2 E2E 闭环 12 步全部通过。
- 本地发布链路（Console 与 Runtime 共用签名密钥和推送密钥）：按 `README.md`“本地开发模式”和“走通一次发布链路”的命令块顺序照抄执行，创建、提交、自审自批 403、审批、签名推送、Runtime 激活、`scriptId` 执行、裸 SQL 400、下线、下线后拒绝执行均符合预期。
- 实测确认的行为：不设置共享密钥时，两个进程各自生成临时密钥，发布接口返回 502（`push_failed`），Runtime 的拒绝原因是验签失败。
- 未执行：Docker Compose 启动和 Docker E2E（本机 Docker 守护进程未运行）。根 `docker-compose.yml` 只以占位值通过了 `docker compose config` 校验。

2026-08-09：切片 38 Console 下线发送端

- mvn test：306 例通过（0 失败，12 模块全绿），较前 304 新增 2 例（PushService deactivate 测试）。
- Console 下线发送端：PushService.deactivate()（携带共享密钥推送到 /api/packages/deactivate）+ ScriptController POST /api/scripts/deactivate（script:publish 权限，CurrentActor 操作人）。
- Docker E2E on PostgreSQL 18/18 通过（新增 Step 14/15 下线闭环：Console 推下线 -> Runtime 停用 -> 执行被拒 -> active_packages 置 INACTIVE）。
- 硬阻断清零：Console 下线发送端已补齐；剩余仅达梦方言抽样验证。

2026-08-09：切片 38 治理弱点收紧（fail-closed 加固）

- `mvn test`：304 例通过（0 失败，12 模块全绿）；Docker E2E on PostgreSQL 16/16 通过。
- 收紧第二次复核发现的 5 项 fail-OPEN 治理弱点：
  1. datasourcePermissions 缺失 fail-OPEN -> fail-closed（Query+Repair，Javadoc 与代码对齐）。
  2. 未声明数据源回退 default 仍经 fail-closed 权限校验（不再静默放行）。
  3. 提交人/审批人 null 守卫 fail-OPEN -> null-safe fail-closed（ScriptLifecycleService）。
  4. 移除 executeQuery 4 参重载（绕过切片 37 路由的死 API）；3 参遗留路径文档化为 internal。
  5. 共享密钥 String.equals -> MessageDigest.isEqual 常量时间比较。
- 测试同步：legacy-allow 测试翻转为 fail-closed 拒绝；测试包 helper 镜像 PackageBuildService 始终声明 datasourcePermissions + scriptDatasource。

2026-08-09：第二次整体生产准入复核（切片 30-37 关闭后）

- `mvn test`：304 例通过（0 失败，12 模块全绿）；Docker Compose E2E on PostgreSQL 16/16 通过。基线已复核确认。
- 结论：只读动态查询具备灰度试运行条件；整体接入生产做日常运维仍不建议。
- P0 治理强制闭环（切片 30-34）+ 运营支撑（切片 35 可观测/CI、切片 36 数据源管理、切片 37 灰度本体）全部代码验证关闭。
- 复核发现应收紧的治理弱点（非硬阻断）：datasourcePermissions 缺失时 fail-OPEN（Javadoc 误标 fail-closed）、未声明数据源回退 default 而非拒绝、提交人/审批人 null 守卫 fail-OPEN、公共 executeQuery 3/4 参重载绕过切片 37 路由、共享密钥明文比较。详见差距分析第二次复核节。
- 硬阻断：达梦方言抽样验证、Console 缺下线发送端。

2026-08-09：切片 37 只读灰度本体（数据源声明路由）

- `mvn test`：通过（304 个测试，0 失败，12 模块全绿），较切片 36 基线 301 新增 3 例（QueryDatasourceRoutingTest）。
- ScriptVersionEntity 增 datasource 列（V11 迁移）；PackageBuildService 按脚本填充 datasourcePermissions + scriptDatasource。
- QueryExecutionService/RepairExecutionService 按脚本声明的数据源路由：校验数据源在授权范围内 + 表在数据源授权表清单内，再路由执行。
- Docker E2E on PostgreSQL 16/16 通过（V11 迁移在真实 PG 应用成功，遗留 default 数据源脚本兼容）。
- 仍待（上线阻断）：达梦方言抽样验证；前端纳入 Maven；多实例限流 Redis。

2026-08-09：切片 36 业务数据源管理 API

- `mvn test`：通过（301 个测试，0 失败，12 模块全绿），较切片 35 基线 296 新增 5 例（DataSourceControllerTest 2 + DataSourceSyncTest 3）。
- DataSourceController（CRUD，`datasource:manage`）：admin 可创建/查询数据源，驱动类按 jdbcUrl 推断。
- Runtime DataSourceSyncService：启动+定时（60s）从 data_sources 表同步 enabled 数据源到 DynamicDataSourceManager，password_ref 按 env:VARNAME 从环境变量解析（不落明文）。
- 仍待（只读灰度本体）：发布包声明目标数据源 + QueryExecutionService 按声明路由（触及 Runtime 执行保护区，需人工确认）。

2026-08-09：切片 35 可观测 + CI

- `mvn test`：通过（296 个测试，0 失败，12 模块全绿），较切片 34 基线 292 新增 4 例（ConsoleActuatorTest 2 + RuntimeActuatorTest 2）。
- actuator + micrometer-registry-prometheus 接入 Console/Runtime：`/actuator/health`、`/actuator/prometheus`、`/actuator/metrics` 匿名可访问（需显式 `management.prometheus.metrics.export.enabled=true`）。
- 结构化日志：logback-spring.xml 含 traceId MDC（Console+Runtime）。
- Console 补 TraceIdFilter + RateLimitFilter（与 Runtime 行为一致）。
- GitHub Actions CI：push/PR 触发 `mvn -B test`，失败上传 surefire 报告。
- Docker E2E on PostgreSQL 16/16 通过（新增 Step 16 actuator/health）。

2026-08-09：第五阶段切片 34（执行语义对齐）

- `mvn test`：通过（292 个测试，0 失败，12 模块全绿），较切片 33 基线 285 新增 7 例。
  - `ScriptResolverTest` 4 例（scriptId 解析成功、未知 scriptId 拒绝、空 scriptId 拒绝、contentHash 不匹配拒绝）。
  - `QueryExecutionContractTest` 3 例（脚本引用执行成功、裸 SQL 拒绝、未知 scriptId 拒绝）。
  - 既有 34 例服务单元测试（Query/Repair/Adapter Service）零改动通过。
- E2E 闭环 12 步全部通过：Step 9 脚本引用执行查询 rows=1，Step 10 裸 SQL 请求被拒（缺 scriptId）。
- 代码级实现：`ScriptResolver` 按 scriptId 从激活包解析内容并校验 contentHash；`QueryController`/`RepairController`/`HttpAdapterController` 改为脚本引用模式，缺 scriptId 返回 400。
- 既有调用方影响：本计划内 Console（PushService）与 Runtime 插件为唯一已知调用方，须改用 scriptId 引用。

2026-08-09：第五阶段切片 33（Runtime 闭环与可靠性）

- `mvn test`：通过（285 个测试，0 失败，12 模块全绿），较切片 32 基线 277 新增 8 例。
  - `RuntimeAuditPersistenceTest` 2 例（AuditRecordRepository 装配非 null、关键审计落库可查回）。
  - `ActivePackagePersistenceTest` 2 例（激活包落库 + 重启重载验签、篡改 payload 重载验签失败置 INACTIVE 不激活）。
  - `HttpTargetSyncTest` 2 例（DB enabled 目标同步到注册表、disabled 目标不同步）。
  - `PackageDeactivateTest` 2 例（下线后 getActivePackage 返回 null + 关键审计、未认证 401）。
  - 既有 `PackageVerificationServiceTest`（5）、`PackageReceiveAuthIntegrationTest`（4）、`HttpTargetRegistryTest`（8）无回归。
- 代码级实现：Runtime 装配 `@EntityScan`/`@EnableJpaRepositories`/`@EnableScheduling`；`active_packages` 表（V10）+ `PackageVerificationService` 落库与 `@PostConstruct` 重载验签；`HttpTargetSyncService` 启动+定时从 `http_targets` 同步；`deactivate()` 下线端点受共享密钥保护。
- 共享 PostgreSQL 拓扑：Console 经 Flyway 建表，Runtime `ddl-auto=validate` 校验，不自建迁移，避免 schema 双写漂移。
- 仍待 Docker E2E on PostgreSQL 验证（含重启重载、审计持久化、HTTP 目标同步），随切片 34 收口执行。

2026-08-09：生产准入复核（独立代码级重审，非仅依据文档）

- `mvn test`：通过（277 个测试，0 失败，12 模块全绿），独立重跑确认切片 32 基线成立。
- 代码级复核切片 30-32 强制项均已真实落地（非"声明有、强制无"）：
  - `SqlGuardService` 基于 JSQLParser 解析树分类（非字符串前缀），`TRUNCATE/DROP/ALTER/CREATE/GRANT` 恒拒绝。
  - `RepairExecutionService` 审批凭据校验 + contentHash 内容绑定 + 表级白名单 + 事务化 `MAX_AFFECTED_ROWS=100` 超限回滚。
  - `ScriptLifecycleService:167` 提交人≠审批人强制（违例 403）；actor 绑定登录用户。
  - `KeyProvider` prod fail-fast（禁临时密钥）；`PushSecretAuthenticationFilter` 收包端点 401。
- 硬阻断确认（切片 33/34 未实现）：激活包仅内存（`PackageVerificationService:44` AtomicReference，重启即丢）、Runtime 执行审计落内存 fallback、`HttpTargetRegistry` 生产不注册、无回滚/下线端点；query/adapter 仍执行请求体内容而非签名包脚本。
- 修正：前端构建产物现已正确 gitignore（`static/console/` 跟踪数为 0），原"产物直接提交 git"不再成立；但前端仍未纳入 Maven 构建。
- Docker Compose E2E on PostgreSQL 已通过（2026-08-09，15 步）；仍不完整/未验证：达梦方言未抽样验证；无 CI；集成测试全 H2。

2026-08-08：第五阶段切片 32（密钥与凭据固化）

- `mvn test`：通过（277 个测试，0 失败，较切片 31 新增 24 例）
  - KeyProviderTest 10 例（prod fail-fast、环境变量密钥、JDK keytool 生成 JKS 的多 keyId 装配/覆盖/回退/错误密码）
  - PushSecretAuthenticationFilterTest 7 例（401 拒绝/放行/GET 不受影响）
  - PackageReceiveAuthIntegrationTest 4 例（真实 Spring Security 过滤器链）
  - PushServiceTest 3 例（JDK HttpServer 验证共享密钥头）
- prod fail-fast 真实 jar 启动验证：缺密钥时 EXIT=1，错误信息含两种修复路径。
- E2E 闭环测试 12 步全部通过（新增 Step 5c 未认证推送 401 负例；推送链路携带共享密钥）。
- 凭据出库：根 compose 全部密码改为必填环境变量引用，新增根与 deploy 的 `.env.example`；`docker compose config` 校验通过。
- 实现原则：仅用 JDK 标准 KeyStore 与 Spring Security/Boot 标准机制，未新增第三方依赖。

2026-08-08：第五阶段切片 31（身份与追责）

- `mvn test`：通过（253 个测试，0 失败，较切片 30 新增 10 例）
  - GovernanceActorTest 6 例（审计 actor 为登录用户、自审自批 403、越权 403、角色分配/回收关键审计与 RBAC 负例）
  - DataInitializerTest 4 例（prod 不产生测试账号、缺密码不初始化）
- E2E 闭环测试 11 步全部通过（新增自审自批拒绝负例；提交/审批改为双账号流程）。
- 附带修复既有缺陷：RBAC 越权原返回 500（AccessDeniedException 被通用异常处理器吞掉），现正确返回 403。

2026-08-07：第五阶段切片 30（SQL Guard 与数据修复强制化）

- `mvn test`：通过（243 个测试，0 失败，较前次基线新增 34 例）
  - SqlGuardServiceTest 46 例（JSQLParser 解析树方案，含注释混淆、多语句、内联注释写操作等绕过负例）
  - RepairExecutionServiceTest 16 例（审批凭据校验、内容 hash 绑定、表级白名单、超行数上限事务回滚）
  - QueryExecutionServiceTest 10 例（表级白名单，含子查询越权拒绝）
  - PackageBuildServiceTest 8 例（治理凭据嵌入与签名保护，fail-closed 负例）
- E2E 闭环测试 10 步全部通过（修复 Runtime 启动回归后，含治理凭据的新发布链路验签加载与执行正常）。
- 当前基线整体升级待第五阶段全部切片关闭后执行（见 `docs/plans/2026-08-07-0000-fifth-stage-production-gate.md`）。

2026-07-11：切片 12-15 功能完善

- `mvn test`：通过（148 个测试，0 失败）
  - 密钥轮换测试 7 个（初始化/轮换/多轮换共存/旧密钥可用/移除/异常）
  - RBAC 全覆盖测试 10 个（7 种角色权限隔离 + 交叉验证）
  - 前序测试 131 个继续通过

2026-07-11：切片 9-11 审计持久化 + 密钥管理 + Docker

- `mvn test`：通过（130 个测试，0 失败）
  - 审计服务测试 8 个（写入/查询/脱敏/关键审计）
  - SM4 国密测试 5 个（往返/空串/长文/错误密钥/不同 IV）

2026-07-10：端到端集成测试

- E2E 闭环测试：10 步全部通过

## 待验证

- Docker Compose E2E on PostgreSQL 已通过（2026-08-09，15 步：含激活包重启重载、审计持久化、脚本引用执行、裸 SQL 拒绝）；
- 达梦数据库真实环境验证。
