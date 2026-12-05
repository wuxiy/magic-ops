# 系统基线

## 架构目标

MagicOps 必须：

1. 保留 magic-api 在线开发、在线调试和动态 API 映射能力；
2. 支持在医院/政务内网项目中嵌入部署或网关部署；
3. 分离 Console 和 Runtime；
4. 强制审批、审计、签名和 Runtime 验签；
5. 生产 Runtime 以只读模式运行；
6. 支持受控 SQL、HTTP、加解密能力，后续支持 Redis/MQ；
7. 支持 Arthas Java 线上诊断；
8. 后续支持多项目、离线交付和医卫模板；
9. 满足安全、审计和可追溯要求。

## 逻辑架构

```text
Management / Operations Network
  ├── magicops-console
  │     ├── Portal / admin console / diagnosis UI
  │     ├── edit/debug (magic-editor, debugging only)
  │     ├── approval
  │     ├── signing
  │     ├── online push release / deactivate
  │     ├── audit query
  │     └── magicops-diagnosis module
  │           └── Arthas session control (simulated unless a Tunnel Server is configured)

Production / Business Network
  ├── magicops-runtime
  │     ├── package verification / activation / reload
  │     ├── script-reference execution (query / repair / HTTP adapter)
  │     ├── SQL Guard
  │     ├── CryptoModule
  │     ├── HTTP integration module
  │     └── execution audit
  ├── Arthas Tunnel Server (independent deployment)
  └── Business systems / DB / HIS / EMR / LIS / PACS / Insurance / Regional platforms
```

## 分层

| 层 | 组件 |
|---|---|
| 展示层 | `magicops-console` 托管的 Portal、管理控制台、诊断中心三个 Vue 3 SPA，以及带插件的 magic-editor |
| 治理层 | Auth/RBAC、Approval、Audit、Signature Publish、SQL Guard、Risk Control |
| 执行层 | magic-api 脚本引擎（Console 内调试执行）、Runtime 执行服务、Dynamic API Dispatcher、Interceptors |
| 集成层 | JDBC/多数据源、HTTP client、Crypto provider、Arthas Tunnel client |
| 基础设施层 | PostgreSQL、日志存储、key store、Arthas Tunnel Server |

## 部署形态

| 形态 | 状态 |
|---|---|
| Console + Runtime | 当前形态：两个独立进程，Docker Compose 编排，共享 PostgreSQL。 |
| Console + 多 Runtime | 后续集中管理形态。 |
| Embedded Runtime | 未实现；目标是嵌入业务 Spring Boot 系统，提供受控动态 API 和修复脚本。 |
| Gateway Runtime | 未实现；目标是作为独立内网集成网关。 |
| Diagnosis Center | 已随 Console 提供，默认模拟态；Arthas Tunnel Server 独立部署在生产网。 |

## 技术选型

| 领域 | 基线 |
|---|---|
| JDK | JDK 21 |
| 后端框架 | Spring Boot 3.3.5 |
| magic-api | 上游 2.2.2 制品（`magic-api`、`magic-api-servlet-jakarta`、`magic-api-spring-boot-starter`）；`magic-api-source/` 是上游源码快照，不参与主构建 |
| 安全 | Spring Security |
| 平台元数据库 | PostgreSQL（Console 经 Flyway 管理 schema，Runtime 只校验） |
| 业务数据源 | 通过数据源管理 API 注册，脚本按声明的数据源路由；首个目标库是达梦，真实环境验证待完成 |
| SQL 解析 | JSQLParser 4.9 解析树；核心 Guard 行为不能依赖字符串检查 |
| 加解密 | BouncyCastle：AES-GCM、SM4、HMAC |
| 日志 | Logback 结构化日志（含 traceId）；Loki/ELK/OpenSearch 按部署条件接入 |
| 构建 | Maven（后端）；npm（两个 Vue 3 前端，未纳入 Maven 构建） |
| 部署 | Docker Compose；后续支持内网制品库和离线包 |

## 仓库结构

单仓库，Maven 多模块。模块职责见 `module-boundaries.md`，目录地图见 `docs/context/codebase-map.md`。

采用多应用形态：

- `magicops-console` 独立启动，负责编辑、调试、审批、签名、发布推送、下线和审计查询；
- `magicops-runtime` 独立启动，负责接收发布包、验签、加载、执行和审计；
- 共享能力沉淀到 `magicops-core`、`magicops-governance`、`magicops-audit`、`magicops-sign`、`magicops-sql-guard`、`magicops-http`、`magicops-crypto`、`magicops-diagnosis` 等模块。

Maven `groupId` 使用 `top.cywu`。Java package 使用 `top.cywu.magicops` 前缀；`magic-api` 源码保留上游包名。

`magic-api` 源码使用 `git subtree` 方式引入。该方式保留上游来源，同时符合单仓库推进方式。后续如需独立维护上游 fork，可在模块边界稳定后再拆分。
