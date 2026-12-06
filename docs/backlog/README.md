# 工作队列

## 目的

本文件列出 AI 可检查或执行的候选工作。Backlog 不替代 requirements、owner docs 或 plans，只用于选择下一项切片。

## 工作项

开放项于 2026-12-05 按 `docs/analysis/2026-08-07-production-readiness-gap-analysis.md` 第二次复核和各计划的遗留事项重新整理。开放项都没有经过人工确认，目前没有 `ready` 工作项。

| 优先级 | 工作项 | 需求 | Owner Doc | 计划 | 状态 | AI 自主性 | 阻塞 | 最近检查 |
|---|---|---|---|---|---|---|---|---|
| P0 | 达梦方言抽样验证（JSQLParser、`active_packages` TEXT、`data_sources` 同步） | `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | `docs/architecture/security-and-governance.md` | `docs/plans/2026-08-07-0000-fifth-stage-production-gate.md` | blocked | ask-first | 需要真实达梦环境和目标业务库授权 | 2026-12-05 |
| P1 | Arthas 真实 Tunnel 联调与诊断持久化（含会话结束后输出归档；“命令下发到输出开始 < 2 秒、同时管理 50 个目标应用”未验证） | TBD | `docs/architecture/security-and-governance.md` | TBD | needs-plan | ask-first | 需要真实 Tunnel Server 环境；尚未建计划 | 2026-12-06 |
| P1 | 前端纳入 Maven / CI 构建 | TBD | TBD | TBD | needs-requirement | plan-first | none | 2026-12-05 |
| P1 | 项目 / 环境管理 API（创建、查询、修改；不含成员管理和删除） | TBD | `docs/architecture/security-and-governance.md` | `docs/plans/2026-12-06-0000-doc-implementation-gap-closure.md` | done | plan-first | none | 2026-12-06 |
| P1 | 集成测试补齐（真实 PostgreSQL / 达梦） | TBD | TBD | TBD | needs-requirement | plan-first | none | 2026-12-05 |
| P1 | magic-editor 与生产执行路径边界的入口提示（UI） | TBD | `docs/architecture/release-and-runtime.md` | TBD | needs-requirement | plan-first | none | 2026-12-05 |
| 待定 | 资源 CRUD（HTTP 目标、数据源等）操作人绑定登录身份 | TBD | `docs/architecture/security-and-governance.md` | TBD | needs-requirement | plan-first | none | 2026-12-05 |
| 待定 | 发布历史落库：发布流程不写 `publish_packages` 表，控制台“发布历史”页始终为空 | TBD | `docs/architecture/release-and-runtime.md` | `docs/plans/2026-12-06-0000-doc-implementation-gap-closure.md` | done | plan-first | none | 2026-12-06 |
| 待定 | Console 限流把静态资源计入每 IP 每分钟 60 次，连续整页刷新会返回 429；429 响应的中文提示被写成问号 | TBD | `docs/architecture/module-boundaries.md` | `docs/plans/2026-12-06-0000-doc-implementation-gap-closure.md` | done | plan-first | none | 2026-12-06 |
| 待定 | 诊断命令执行没有审计、没有审计查询、会话超时不关闭 | TBD | `docs/architecture/security-and-governance.md` | `docs/plans/2026-12-06-0000-doc-implementation-gap-closure.md` | done | plan-first | none | 2026-12-06 |
| 待定 | 回滚只能靠重新推送，没有回滚端点 | TBD | `docs/architecture/release-and-runtime.md` | `docs/plans/2026-12-06-0000-doc-implementation-gap-closure.md` | done | plan-first | none | 2026-12-06 |
| 待定 | 编排把签名私钥交给了 Runtime，Runtime 也要求私钥才能启动 | TBD | `docs/architecture/decisions/0001-first-stage-scope-and-runtime-release.md` | `docs/plans/2026-12-06-0000-doc-implementation-gap-closure.md` | done | plan-first | none | 2026-12-06 |
| P2 | `HttpClientService` 补齐重试 / 熔断与 authConfig 注入 | TBD | `docs/architecture/module-boundaries.md` | TBD | needs-requirement | plan-first | none | 2026-12-05 |
| P2 | 可配置多级审批；诊断高危命令走审批流（权限码 `diagnosis:command:approve`；MEDIUM 限频，HIGH 需审批，CRITICAL 多人审批、默认拒绝） | TBD | `docs/architecture/security-and-governance.md` | TBD | idea | ask-first | 用户 2026-12-06 决定暂不实现：需要审批的命令保持一律拒绝，等“真实 Tunnel 联调与诊断持久化”立项时再议 | 2026-12-06 |
| 待定 | 诊断报告生成与导出（PDF/HTML）、命令模板版本管理 | TBD | `docs/architecture/security-and-governance.md` | TBD | idea | ask-first | 用户 2026-12-06 决定暂缓：依赖诊断持久化，导出格式未定 | 2026-12-06 |
| 待定 | 审计留存管理（原 Arthas 需求写的是审计记录保留 180 天） | TBD | `docs/architecture/security-and-governance.md` | TBD | idea | ask-first | 用户 2026-12-06 决定不做自动删除；容量成为问题时只做归档 | 2026-12-06 |
| 待定 | SQL Guard 策略管理 | TBD | `docs/architecture/security-and-governance.md` | TBD | idea | ask-first | 用户 2026-12-06 决定不做：策略继续随发布包走，需要时最多做只读查看 | 2026-12-06 |
| P2 | 多实例限流与会话状态外置（Redis） | TBD | TBD | TBD | idea | plan-first | 仅多实例部署时需要 | 2026-12-05 |
| P0 | 搭建 MagicOps 单仓库 | `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | `docs/architecture/system-baseline.md` | `docs/plans/2026-07-09-0000-first-stage-implementation-plan.md` | done | plan-first | none | 2026-12-05 |
| P0 | 定义脚本生命周期模型 | `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | `docs/design/flow-overview.md` | `docs/plans/2026-07-09-0000-first-stage-implementation-plan.md` | done | plan-first | none | 2026-12-05 |
| P0 | 定义发布包与 Runtime 验签契约 | `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | `docs/architecture/release-and-runtime.md` | `docs/plans/2026-07-09-0000-first-stage-implementation-plan.md` | done | ask-first | none | 2026-12-05 |
| P1 | 动态查询 API 第一切片 | `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | `docs/design/feature-inventory.md` | `docs/plans/2026-07-09-0000-first-stage-implementation-plan.md` | done | plan-first | none | 2026-12-05 |
| P1 | 受控数据修复第一切片 | `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | `docs/design/flow-overview.md` | `docs/plans/2026-07-09-0000-first-stage-implementation-plan.md` | done | ask-first | none | 2026-12-05 |
| P1 | HTTP 接口适配第一切片 | `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | `docs/architecture/module-boundaries.md` | `docs/plans/2026-07-09-0000-first-stage-implementation-plan.md` | done | plan-first | none | 2026-12-05 |
| P2 | Arthas 诊断中心调研 | TBD | `docs/architecture/security-and-governance.md` | `docs/plans/2026-07-11-0001-third-stage-refinement-and-arthas.md` | done | research-only | none | 2026-12-06 |
| P2 | 审计事件补全（Console 发布与下线写 `PACKAGE_SIGNED`、`PACKAGE_PUSHED`、`PACKAGE_DEACTIVATED`） | TBD | `docs/architecture/security-and-governance.md` | `docs/plans/2026-12-05-0000-console-publish-audit.md` | done | plan-first | none | 2026-12-05 |
| P1 | 生产凭据必填校验与 CI 密钥扫描（prod 下 `DB_PASSWORD`、`RUNTIME_PASSWORD` 缺失即启动失败；gitleaks 扫描新增提交） | TBD | `docs/architecture/security-and-governance.md` | `docs/plans/2026-12-05-0001-prod-secrets-fail-fast-and-ci-secret-scan.md` | done | plan-first | none | 2026-12-05 |

已完成项的证据见各计划的实施记录和 `docs/logs/` 的日记。阶段进度和验证基线各有一份截至 2026-12-06 的历史快照：`docs/analysis/2026-12-06-0001-implementation-roadmap.md`、`docs/analysis/2026-12-06-0000-known-good-baselines.md`。

## 就绪不变量

`ready` 表示以下条件全部成立：

- 需求路径存在，且有可测试验收标准；
- owner doc 路径存在，且对该切片不是已知过期；
- `make` 列出的验证命令是真实命令；
- 没有阻塞性开放问题，或开放问题已明确非阻塞；
- 保护区分级已在 `AGENTS.md` 的“人工确认”一节给出；
- `make check-trace BASE=<ref>` 对这批变更不报缺少计划。

Agent 可以基于证据把过期行从 `ready` 降级为 `needs-*` 或 `blocked`。没有人工确认或人工认可的 owner-doc 证据时，Agent 不得把行升级为 `ready`、把自主性改为 `implement` 或清除 blocker。

## 状态值

- `idea` - 尚未准备实现。
- `needs-requirement` - 有原始输入，但没有可实现需求。
- `needs-design` - 有需求，但 owner doc 缺失或过期。
- `needs-plan` - owner docs 存在，但实现前需要计划。
- `needs-implementation` - 计划已存在，等待进入实现。
- `ready` - AI 可按自主性标签推进。
- `in-progress` - 正在实现或计划中。
- `blocked` - blocker 解决前不能推进。
- `done` - 已完成并验证。

## 自主性取值

- `implement` - AI 读取列出的需求、owner doc 和验证命令后可以实现。
- `plan-first` - AI 可以起草或更新计划；实现必须等待计划审查和必要证据。
- `ask-first` - 修改代码、用户可见行为、契约或保护区前必须先问。
- `research-only` - AI 可以检查、总结和提出选项，但不得修改产品行为。
- `blocked` - blocker 解决前 AI 不得推进。

## 选择规则

评审可用性为 `human`：保护区没有人工评审可用时，状态保持 `plan-first` 或 `blocked`。

用户要求 AI 继续但没有指定任务时，选择本表优先级最高、状态为 `ready`、自主性为 `implement` 且阻塞为 `none` 的工作项。没有安全的 `implement` 项时，概述优先级最高的 `blocked`、`plan-first` 或 `ask-first` 项，并请求决策。
