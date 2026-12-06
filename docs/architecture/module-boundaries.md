# 模块边界

## 边界原则

尽量保持 magic-api 执行核心稳定。MagicOps 治理能力应放在 resource、interceptor、module、signing 和 Runtime 边界中，而不是硬编码进脚本引擎。

## 模块

各模块的职责见模块内的 `package-info.java`，Console 与 Runtime 的分工见根 `AGENTS.md`。这里只列从目录看不出的约束。

### magicops-core

非职责：

- 审批流程；
- 签名；
- 用户管理；
- 环境特定策略存储。

### magicops-runtime

禁止：

- 在线编辑；
- 保存草稿；
- 绕过审批；
- 加载未签名脚本；
- 在生产直接执行临时 SQL。

### magicops-audit

高风险操作的关键审计写入失败必须阻断执行。导出走 `GET /api/audit/export`（CSV，权限 `audit:export`，切片 47）；诊断审计只对持有 `diagnosis:audit:read` 的角色可见。

### magicops-crypto

脚本必须使用 key ID，不能包含原始密钥。

### magicops-http

脚本不得调用任意 URL。

### magicops-diagnosis

禁止：

- 自由执行模板之外的任意 Arthas 命令；
- 未经审批执行可能修改 JVM 状态的命令；
- 未脱敏就存储或展示诊断输出；
- 把 Tunnel Server 暴露到公网；
- 把诊断混入 Runtime 执行路径。

权限码、风险分级、脱敏要求和 Tunnel 部署约束见 `docs/architecture/security-and-governance.md`。

## 暂缓模块

| 模块 | 阶段 |
|---|---|
| magicops-redis | 后续 |
| magicops-mq | 后续 |
| magicops-spring-boot-starter | 未创建：两个应用当前直接依赖 `magic-api-spring-boot-starter` |

## Runtime 拦截器形态

Runtime 执行是受保护的 `try/finally` 流水线。具体拦截器实现可以不同，但成功和失败路径都必须显式处理审计与脱敏。

限流按客户端 IP 每分钟 60 次，超出返回 429（UTF-8 JSON）。Console 只对 SPA 静态资源链豁免，豁免的路径与放行链共用一份定义；Runtime 没有 SPA，所有路径都计数。
