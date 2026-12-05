# AGENTS.md

MagicOps 是面向医卫与政务内网的受控动态开发、接口集成、数据修复与 Java 诊断平台，基于 `magic-api` fork 构建（Java 21、Spring Boot 3.3.5、Maven 多模块）。Console（端口 8080，管理网）负责编辑、审批、签名和发布；Runtime（端口 8081，生产网）只加载验签通过的发布包并受控执行。

## 常用命令

后端在仓库根目录用 Maven 执行。前端是两个独立的 npm 工程（`magicops-console/frontend`、`magicops-console/frontend-diagnosis`），未接入 Maven 构建。

| 目的 | 命令 |
|---|---|
| 编译 | `mvn compile` |
| 安装到本地仓库（跳过测试） | `mvn install -DskipTests` |
| 全量单元/集成测试 | `mvn test` |
| 单模块测试 | `mvn test -pl magicops-sign` |
| 单个测试类或方法 | `mvn test -pl magicops-sign -Dtest=KeyProviderTest#failFast_whenNoKeysAndEphemeralDisabled` |
| 前端类型检查并构建 | 在对应前端目录执行 `npm ci && npm run build` |
| E2E 闭环（H2） | 先 `mvn install -DskipTests`，再 `bash docs/testing/e2e/e2e-closed-loop-test.sh` |
| 本地启动 Console / Runtime | `java -jar magicops-console/target/magicops-console-0.1.0-SNAPSHOT.jar`，Runtime 同理 |

单模块命令从本地仓库解析兄弟模块，首次使用前先执行 `mvn install -DskipTests`。完整命令（含 Docker + PostgreSQL E2E、Docker Compose 启动）、端口和本地账号见 [docs/context/project-context.md](docs/context/project-context.md)。

## 硬约束

- 仓库是长期事实源，聊天只是临时工作界面。结论写进 `docs/`，不要把聊天摘要当作项目记忆。
- 未真实运行并通过验证命令，不得声称构建或测试验证成功。
- 未经人工确认不得放松保护区。各区域的默认等级（`plan-first` / `ask-first`）和所需证据以 [ai-autonomy-policy.md](docs/context/ai-autonomy-policy.md) 为准。
- 命中计划触发条件时，先在 `docs/plans/` 建立计划。触发条件和无计划路径以 [application-development-workflow.md](docs/process/application-development-workflow.md) 为准。

## 开始前

非平凡工作开始前，先读 [docs/index.md](docs/index.md)，再读 [docs/context/README.md](docs/context/README.md) 列出的必读上下文。

## 按需深入

| 当你要… | 读 |
|---|---|
| 判断任务类型、查找 owner doc | [docs/context/ai-working-rules.md](docs/context/ai-working-rules.md) |
| 完成变更后更新文档 | [docs/context/ai-working-rules.md](docs/context/ai-working-rules.md) |
| 了解模块、依赖层、信任边界、Spring Profile | [docs/context/codebase-map.md](docs/context/codebase-map.md) |
| 走默认开发流程、判断是否需要计划 | [application-development-workflow.md](docs/process/application-development-workflow.md) |
| 选择下一项工作 | [docs/backlog/README.md](docs/backlog/README.md) |
| 确认命名和语言约定 | [docs/context/conventions.md](docs/context/conventions.md) |
| 修改前端界面 | [DESIGN.md](DESIGN.md)、[PRODUCT.md](PRODUCT.md) |
