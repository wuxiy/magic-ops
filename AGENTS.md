# AGENTS.md

MagicOps 是面向医卫与政务内网的受控动态开发、接口集成、数据修复与 Java 诊断平台（`magic-api` fork，Java 21、Spring Boot 3.3.5、Maven 多模块）。Console（8080，管理网）负责编辑、审批、签名和发布；Runtime（8081，生产网）只加载验签通过的发布包并受控执行。

## 验证

构建和验证命令见 `make`（不带参数即列出全部命令）。未真实运行并通过验证命令，不得声称构建或测试验证成功。结论写进 `docs/logs/<year>/<month-day>.md`，不要只留在对话里。

## 人工确认

下面两类区域是保护区。AI 可以把规则收紧，没有人工确认不得放松：

| 区域 | 动手前 |
|---|---|
| 认证与授权；审计可靠性与脱敏；外部 HTTP 集成；部署与环境行为 | 先写计划，计划评审通过后才实现 |
| 审批、签名与发布；Runtime 生产执行；SQL Guard 与数据修复；密钥管理与加解密；Arthas 诊断命令 | 先问，得到人工确认后才实现 |

两类区域都需要对应的 owner doc 和测试作为证据。归档或删除 owner doc 同样需要人工批准。`docs/backlog/README.md` 中的工作项，没有人工确认不得升级为 `ready`、改为 `implement` 或清除 blocker。
