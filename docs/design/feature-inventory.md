# 功能清单

## 已实现功能

| 功能 | 状态 | 归属 | 说明 |
|---|---|---|---|
| 项目脚手架 | **done** | architecture | 基于 magic-api 的 MagicOps 单仓库结构，Spring Boot 3.3.5 + JDK 21。 |
| Portal 与单点登录 | **done** | console | Portal 落地页与统一登录；magic-editor、管理控制台和诊断中心共享 Session。 |
| 管理控制台 | **done** | console | Vue 3 + Element Plus 单页应用：审批、审计、用户、密钥、发布历史。 |
| 脚本编辑器 | **done** | console | magic-editor，带 HTTP 目标管理和审批状态面板插件；只用于开发和调试，不承担生产执行。 |
| 诊断中心界面 | **done** | diagnosis | Vue 3 + xterm.js 终端：创建会话、选择命令模板、WebSocket 实时输出。 |
| 脚本生命周期 | **done** | governance + console | 12 种状态，DRAFT → APPROVED → PUBLISHED → DISABLED/ROLLED_BACK。 |
| 审批流 | **done** | console | 高风险脚本和写操作必须审批，提交人与审批人分离，关键审计阻断。 |
| 用户管理与认证 | **done** | console | BCrypt + UserDetailsService；开发账号只在非 prod 环境创建。 |
| RBAC 权限控制 | **done** | console | 7 种角色 + 17 种权限 + @PreAuthorize 方法级授权。 |
| 资源级权限 | **done** | console | @ResourcePermission + AOP + SpEL 资源 ID 提取。 |
| 签名发布 | **done** | sign | SHA-256 + SHA256withRSA，canonical JSON，环境/keyId 校验；回滚是一次新的签名发布；Console 侧签名与推送均写审计。 |
| 发布下线 | **done** | console + runtime | Console 推送下线指令，Runtime 停用激活包并拒绝执行；两侧均写审计。 |
| 密钥管理与轮换 | **done** | sign | 签名密钥由 KeyStore 或环境变量装配，prod 缺密钥时启动失败；KeyRotationService + KeyManagementController。 |
| 动态查询 API | **done** | runtime | 脚本引用执行，SQL 只读，表级白名单，按脚本声明的数据源路由，真实 JDBC 执行。 |
| 受控数据修复 | **done** | runtime | 共用脚本生命周期；dry-run、审批凭据、SQL Guard 写约束、事务化执行与影响行数上限、审计。 |
| HTTP 接口适配 | **done** | runtime | 只访问已注册目标和 allowlist 路径；AES/HMAC 加解密、脱敏和审计。 |
| Runtime 只读模式 | **done** | runtime | 生产 Runtime 不可编辑，只执行验签通过的发布包内脚本。 |
| Runtime 可靠性 | **done** | runtime | 激活包持久化与重启重载、执行审计持久化、HTTP 目标定时同步。 |
| SQL Guard | **done** | sql-guard | JSQLParser 解析树分类、表级白名单、修复约束、危险语句拦截、结果大小限制。 |
| CryptoModule | **done** | crypto | AES-GCM、HMAC-SHA256、SM4 国密、敏感数据脱敏。 |
| 操作审计 | **done** | audit | Console 操作持久化到 PostgreSQL，脱敏后存储。 |
| 执行审计 | **done** | audit + runtime | Runtime 执行和外部操作审计，含 trace ID/SQL 摘要/耗时，持久化到 PostgreSQL。 |
| 元数据持久化 | **done** | console | Flyway 迁移管理 schema，JPA 实体。 |
| 业务数据源管理 | **done** | console + runtime | 数据源 CRUD；Runtime 在启动和定时任务中把启用的数据源同步到数据源管理器。 |
| Arthas 诊断核心链路 | **done** | diagnosis | 会话、命令模板与风险分级、WebSocket、输出脱敏；默认模拟态。 |
| 可观测 | **done** | console + runtime | actuator 健康检查与 Prometheus 指标、结构化日志（traceId）、限流与 TraceId 过滤器。 |
| 持续集成 | **done** | ci | GitHub Actions：push 和 PR 触发 `mvn test`，并用 gitleaks 扫描新增提交中的密钥；手动运行时扫描全部历史。 |
| Docker 部署 | **done** | docker | Dockerfile + docker-compose.yml + prod profile，凭据经环境变量注入；prod 下数据库密码和 Runtime 密码没有默认值，缺失时启动失败。 |

## 未完成

| 功能 | 状态 | 说明 |
|---|---|---|
| Arthas 诊断中心 | 部分完成 | 核心链路可用；没有接入审计，诊断数据未持久化，真实 Tunnel 尚未联调。 |
| 达梦数据库支持 | 未验证 | SQL Guard 和数据修复 dry-run 尚未在真实达梦环境验证。 |
| 发布历史 | 未实现 | 发布流程不写 `publish_packages` 表，控制台“发布历史”页始终为空。 |

未完成事项的跟踪见 `docs/backlog/README.md`。

## 暂不做

| 功能 | 说明 |
|---|---|
| Redis 完整治理 | 当前不需要完整 Redis 操作治理。 |
| MQ 完整治理 | 当前不需要完整 MQ 操作治理。 |
| 多租户管理 | 等项目级隔离需求被验证后再做。 |
| 离线发布包作为主路径 | 当前使用在线推送。 |
| magic-editor 深度改造 | 编辑器只用于调试，生产执行走发布链路，脚本引擎不接入 Runtime。 |
| 完整 UI 重写 | 当前采用 Portal、管理控制台、诊断中心和 magic-editor 并存的混合 UI。 |
| 报表/表单设计器 | 不属于 MagicOps 核心定位。 |

## 功能边界

动态查询 API 默认只读，不应成为隐藏的数据修复路径。

数据修复与动态 API 使用相同脚本生命周期，但必须通过风险等级、资源、审批策略、SQL Guard 模式和执行审计区分。

接口适配可以做转换、签名、加密并调用已注册 HTTP 目标，但不得变成任意外部网络访问。

Arthas 诊断不得混入 Runtime 执行路径。它需要独立的会话、命令、输出和安全模型。
