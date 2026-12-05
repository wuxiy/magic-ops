# 项目上下文

## 目的

这是 AI Agent 开始有效工作前需要读取的最短静态基线：项目身份、文档新鲜度、技术栈和验证命令。

本文件不追踪当前进行中的工作。活跃执行状态请查看 `docs/plans/` 下未完成计划。

## 项目身份

- 项目名称：MagicOps
- 产品类型：医卫/政务内网动态开发、集成运维、数据修复和 Java 诊断平台
- 主要用户：项目开发、实施工程师、运维工程师、技术审批人、安全审计员
- 文档新鲜度：`fresh`

当前可信部分：

- 第一阶段范围（切片 0-5 全部完成）；
- 第二阶段生产可用（切片 6-11 全部完成）；
- 第三阶段功能完善（切片 12-15、17 完成，切片 16 已被取代）；
- Console 到 Runtime 在线推送发布决策；
- 平台持有签名私钥决策；
- 动态 API 与数据修复共用脚本生命周期决策；
- Arthas 诊断中心需求和架构设计已完成；
- Maven 多模块脚手架和构建/验证命令；
- 单元测试基线全部通过，E2E 闭环验证通过（最近的测试数、E2E 步数和切片状态见 `docs/testing/known-good-baselines.md`）。

仍不完整或尚未验证：

- 达梦数据库真实环境验证（当前验证基于 H2 和 PostgreSQL）；
- Arthas 真实 Tunnel 联调与诊断持久化。

## 当前技术基线

- 当前仓库状态：11 个 Maven 模块，26 张数据库表；最近完成的切片和测试基线见 `docs/testing/known-good-baselines.md`。
- 后端栈：Java 21、Spring Boot 3.3.5、Spring Security、Spring Data JPA、Flyway、PostgreSQL。
- 前端：管理控制台和诊断中心是 Vue 3 + Element Plus + Vite 工程，位于 `magicops-console/frontend` 和 `magicops-console/frontend-diagnosis`；脚本编辑器复用 `magic-editor`。
- 数据库 schema：Flyway V1-V11 迁移脚本管理（Console 拥有生产 schema，Runtime 共享 PostgreSQL 以 `ddl-auto=validate` 校验）。
- 认证：数据库用户 + BCrypt + UserDetailsService（替换了静态 admin/admin）。
- 授权：@PreAuthorize 方法级 + @ResourcePermission 资源级 + 7 角色 17 权限。
- 审计：PostgreSQL 持久化 + 敏感数据脱敏 + 分页查询 API。
- 密钥管理：KeyRotationService（轮换/共存/移除）+ JKS 文件 + SM4 国密。
- Runtime 流水线：TraceIdFilter → RateLimitFilter → ResponseMaskingFilter。
- 发布模型：Console 在线推送已签名发布包到 Runtime。
- 部署：Docker Compose（PostgreSQL + Console + Runtime）。

## 验证命令

| 目的 | 命令 |
|---|---|
| 编译 | `mvn compile` |
| 安装到本地仓库（跳过测试） | `mvn install -DskipTests` |
| 打包 | `mvn package -DskipTests` |
| 全量单元/集成测试 | `mvn test` |
| 单模块测试 | `mvn test -pl magicops-sign` |
| 单个测试类 | `mvn test -pl magicops-sign -Dtest=KeyProviderTest` |
| 单个测试方法 | `mvn test -pl magicops-sign -Dtest=KeyProviderTest#failFast_whenNoKeysAndEphemeralDisabled` |
| 前端类型检查并构建 | 在 `magicops-console/frontend` 或 `magicops-console/frontend-diagnosis` 下执行 `npm ci && npm run build` |
| E2E 闭环（H2） | `bash docs/testing/e2e/e2e-closed-loop-test.sh` |
| E2E 闭环（Docker + PostgreSQL） | `bash docs/testing/e2e/e2e-docker-postgres.sh` |
| Console 本地启动 | `java -jar magicops-console/target/magicops-console-0.1.0-SNAPSHOT.jar` |
| Runtime 本地启动 | `java -jar magicops-runtime/target/magicops-runtime-0.1.0-SNAPSHOT.jar` |
| Docker Compose 启动 | `docker compose up --build -d`（先按 `README.md` 准备 `.env`） |

Console 默认端口 8080，Runtime 默认端口 8081。非 `prod` profile 首次启动会创建开发账号：`admin / magicops-admin`、`developer / dev123`、`approver / appr123`。`prod` 不创建测试账号，并且要求数据库密码、Runtime 密码和签名密钥显式提供，缺失时启动失败。

所有命令需要 Java 21。单模块命令要求先执行 `mvn install -DskipTests`；两个 E2E 脚本直接使用 `target/` 下的 JAR，`mvn package -DskipTests` 即可。Docker E2E 会复用根目录的 Compose 项目、覆盖本地 `.env` 且不恢复，并在结束时执行 `docker compose down -v`，只能在专用测试环境运行。最近的测试基线见 `docs/testing/known-good-baselines.md`。

本地走发布链路时，Console 与 Runtime 必须共用同一对签名密钥和同一个推送密钥。不设置时两个进程各自生成临时密钥，Runtime 验签失败，发布接口返回 502；做法见 `README.md` 的“本地开发模式”。

## 当前启用的可选层

- [x] `docs/audits/`
- [x] `docs/testing/`
- [x] `docs/discussions/`
- [x] `docs/analysis/`
- [ ] `docs/lessons/`
- [ ] `docs/skills/`
- [ ] `docs/retrospectives/`

## AI 阻塞条件

出现以下情况时，AI 必须停止或先询问，不能直接实现：

- 修改依赖缺失的构建或验证命令；
- 修改触及保护区，但没有控制它的 owner doc；
- 修改会放松签名、审计、Runtime、SQL Guard 或数据修复控制；
- 代码和 owner docs 的冲突会改变公开契约或安全行为；
- 外部集成行为没有被已提交文档或测试描述。
