# 代码库地图

## 目的

本文件是当前仓库结构、模块依赖层和关键运行边界的地图。验证命令见 `project-context.md`；产品行为和技术结构的细节由 `docs/design/` 和 `docs/architecture/` 的 owner docs 负责，这里只给摘要和入口。

## 仓库结构

- `pom.xml` - Maven 多模块父 POM（JDK 21、Spring Boot 3.3.5、Spring Security、Spring Data JPA、Flyway、JSQLParser 4.9、BouncyCastle；`groupId` 为 `top.cywu`，Java 包前缀为 `top.cywu.magicops`）。
- `magicops-console/` - Console Spring Boot 应用（端口 8080），内含两个前端工程：`frontend/`（管理控制台，`base: '/console/'`）和 `frontend-diagnosis/`（诊断中心，`base: '/diagnosis/'`）。两者均为 Vue 3 + Element Plus 2.9 + Vite + Pinia + vue-router，`npm run build` 产物输出到 Console 的 `src/main/resources/static/` 下由 Console 静态托管；`npm run dev` 把 `/api` 代理到 `localhost:8080`。
- `magicops-runtime/` - Runtime Spring Boot 应用（端口 8081）。
- `magicops-core/` - 共享核心：脚本解析执行集成、HTTP API 映射、参数绑定、模块扩展机制、拦截器钩子。
- `magicops-governance/` - 审批流程、风险评级、脚本状态机、回滚控制。
- `magicops-audit/` - 操作、执行、发布、审批审计；高风险操作的关键审计写入失败必须阻断执行。
- `magicops-sign/` - 发布包规范化、content/metadata/policy hash、私钥签名、Runtime 验签元数据、签名审计。
- `magicops-sql-guard/` - 基于 JSQLParser 解析树做 SQL 分类与表提取（禁止字符串前缀匹配）、表级白名单、dry-run、修复安全检查。
- `magicops-http/` - 已注册目标访问、路径 allowlist、超时/重试/熔断、trace ID 透传；脚本不得调用任意 URL。
- `magicops-crypto/` - 请求/响应加解密、接口签名、防重放、敏感数据脱敏、基于 keyId 的密钥访问（BouncyCastle，SM4 国密）。
- `magicops-diagnosis/` - Arthas 诊断中心（隧道客户端，`magicops.diagnosis.tunnel.enabled=false` 时模拟降级）。
- `magicops-examples/` - 基于 `magic-api-spring-boot-starter` 的示例应用。
- `magic-api-source/` - magic-api 上游 2.2.2 的 git subtree 快照，没有本地修改，不参与主构建；主构建直接依赖上游制品，改它不影响 `mvn` 构建。
- `docker-compose.yml`、`docker/`、`deploy/` - 容器与部署配置。
- `docs/` - 长期项目记忆，入口是 `docs/index.md`。
- `README.md` - 仓库入口；`AGENTS.md` - AI 根入口；`DESIGN.md`、`PRODUCT.md` - 前端视觉系统与产品约束；`magicops-architecture.md`、`magicops-project-doc.md` - 指向 `docs/` 的入口指针。

各模块的完整职责和禁止事项见 `docs/architecture/module-boundaries.md`。

## 模块依赖层

共享库模块均依赖 `magicops-core`。两个应用聚合这些库：

- `magicops-console` 依赖 core、governance、audit、sign、sql-guard、crypto、diagnosis 和 `magic-api-spring-boot-starter`；
- `magicops-runtime` 依赖 core、audit、sign、sql-guard、http、crypto，不含 governance 和 diagnosis。

## Console 与 Runtime 的信任边界

理解 MagicOps 的关键是 Console / Runtime 分离（详见 `docs/architecture/release-and-runtime.md` 和 `docs/architecture/security-and-governance.md`）：

- **Console（管理/运维网）**：在线编辑调试、审批、签名、在线推送发布包到 Runtime、审计查询。持有签名私钥。
- **Runtime（生产/业务网）**：接收已签名发布包，验签后原子加载，只读执行动态 API，经 SQL Guard 和 HTTP 目标守卫，写执行审计。只持有公钥验签材料，绝不持有私钥，绝不暴露编辑端点。

发布链路是 Console 在线推送，不是离线包。签名覆盖脚本内容、路由、数据源/HTTP/key 权限元数据、风险策略、环境、版本、发布人和时间；签名输入是规范化的字节序列（UTF-8、JSON 字典序、LF 换行、SHA-256），不是 zip 二进制。Runtime 对未签名、未知 keyId、环境或版本不兼容、hash 不匹配、状态非法、缺权限元数据、未授权 Console 身份的发布包一律拒绝。回滚必须表现为一次已签名发布动作。

Runtime 执行是受保护的 `try/finally` 流水线（见 `docs/architecture/module-boundaries.md`），成功和失败路径都必须显式处理审计与脱敏。执行采用脚本引用模式：请求只携带 `scriptId`，裸 SQL 和裸目标请求被拒绝。

## 技术基线与 Spring Profile

数据库 schema 由 Console 的 Flyway 迁移管理（脚本在 `magicops-console/src/main/resources/db/migration/`），Runtime 不自建迁移。

| 行为 | 默认 profile（dev） | `prod` profile |
|---|---|---|
| 数据库 | H2 内存库（`MODE=PostgreSQL`） | PostgreSQL |
| 数据库密码 | 空 | `${DB_PASSWORD}`，无默认值，缺失时启动 fail-fast |
| `ddl-auto` | Console `none`，Runtime `update` | `validate` |
| 签名密钥 | 允许临时签名密钥 | `allow-ephemeral-keys: false`，缺持久化密钥时启动 fail-fast |
| 推送共享密钥 | 未配置时收包端点放行并告警 | 未配置时 fail-closed，拒绝所有推送 |
| Runtime Basic 密码 | `runtime / runtime` | `${RUNTIME_PASSWORD}`，无默认值，缺失时启动 fail-fast |

配置文件是 `magicops-console/src/main/resources/application.yml`、`magicops-console/src/main/resources/application-prod.yml` 和 `magicops-runtime/src/main/resources/` 下的同名文件。签名密钥的装配优先级（`magicops-sign` 的 `KeyProvider` / `KeyStoreKeyProvider`）为 KeyStore（JKS/PKCS12，`magicops.sign.keystore.*`）→ 环境变量（`MAGICOPS_PRIVATE_KEY` / `MAGICOPS_PUBLIC_KEY`）→ 临时密钥（仅非 prod）。

`prod` 下数据库密码和 Runtime Basic 密码没有默认值。缺失时由两个应用各自的 `ProdRequiredSecrets`（`EnvironmentPostProcessor`，经 `META-INF/spring.factories` 注册）在连接数据库之前阻断启动。不要用 `${VAR:?提示}` 表达必填：Spring Framework 6.1 把冒号后的内容当作默认值，变量缺失时不会报错。

本地模式下 Console 与 Runtime 是两个进程，未提供共享密钥时会各自生成不同的临时密钥，Runtime 无法验签 Console 推送的发布包。走发布链路前需按 `README.md` 的“本地开发模式”设置共享密钥。根 `docker-compose.yml` 只向容器传入环境变量密钥，不转发 `MAGICOPS_KEYSTORE_*`。

## 常见变更路由

| 变更区域 | 先读 | 再读 |
|---|---|---|
| 第一阶段产品范围 | `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | `docs/design/app-overview.md` |
| 脚本生命周期 | `docs/design/flow-overview.md` | `docs/architecture/module-boundaries.md` |
| Console 到 Runtime 发布 | `docs/architecture/release-and-runtime.md` | `docs/architecture/security-and-governance.md` |
| SQL Guard 或数据修复 | `docs/design/flow-overview.md` | `docs/architecture/security-and-governance.md` |
| 接口适配 | `docs/design/feature-inventory.md` | `docs/architecture/module-boundaries.md` |
| 角色和审批 | `docs/design/roles-and-permissions.md` | `docs/architecture/security-and-governance.md` |
| Arthas 诊断 | `docs/requirements/2026-07-11-0002-arthas-diagnosis-center.md` | `docs/architecture/diagnosis-design.md` |
| Console 前端界面 | `DESIGN.md` | `PRODUCT.md` |
| CI 与密钥扫描 | `docs/architecture/security-and-governance.md` 的“仓库密钥扫描” | `.github/workflows/ci.yml`、`.gitleaks.toml` |

## 需要保守处理的脆弱区域

- 签名与验签；
- 发布包 manifest 与元数据 hash 规则；
- Runtime 热加载和回滚；
- SQL Guard 写操作规则；
- 审计写入可靠性；
- 敏感数据脱敏；
- key reference 与加解密 provider；
- 外部 HTTP 目标 allowlist。
