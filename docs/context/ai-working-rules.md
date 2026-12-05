# AI 工作规则

## 目的

本文件定义 AI 在 MagicOps 中如何接任务、如何协作、变更后如何维护文档。

什么时候必须停下来等待人工输入，见 `ai-autonomy-policy.md`；默认开发流程、计划触发条件和无计划路径见 `docs/process/application-development-workflow.md`；各目录的职责见 `docs/index.md`。

## 任务路由

写代码前先判断任务类型，再读控制该任务的 owner docs：

| 任务类型 | 先读 | 再读或产出 |
|---|---|---|
| 需求澄清 | `docs/requirements/`、`docs/input/` | 未决问题记入 `docs/discussions/`；需求若改变支持基线，同步更新 `docs/design/` 或 `docs/architecture/` |
| 应用层设计变更 | `docs/design/` 下相关 owner doc | `docs/architecture/` 中受影响的技术结构 |
| 架构变更 | `docs/architecture/` 下相关 owner doc | `docs/architecture/decisions/` 中的历史决策 |
| 纯实现变更 | 当前活跃需求、相关 owner doc、`codebase-map.md` 的常见变更路由 | 命中计划触发条件时先在 `docs/plans/` 建计划 |
| 缺陷调查 | `docs/logs/`、`docs/testing/` | 不明显缺陷和回归记入 `docs/bugs/` |
| 验证或审计工作 | `docs/testing/known-good-baselines.md`、`docs/audits/` | 审查记录写入 `docs/audits/` |

其他主题用 `docs/index.md` 查找 owner docs。除非需求、owner doc 和验证路径都已经清楚，否则不要从功能请求直接跳到实现。

## 协作方式

- 优先采用“文件输入、文件输出”：需求和决策从 `docs/` 读取，结论写回 `docs/`。
- 找不到被引用的文件时，先检查 `docs/archive/`，再判断它不存在。

## 文档规则

目录职责以 `docs/index.md` 为准。以下是对 AI 写文档的补充约束：

- `docs/design/` 和 `docs/architecture/` 只保存当前支持的稳定基线，不保存谈判过程流水账。
- 只有当经验或方法稳定复用时，才写入 `docs/lessons/` 或 `docs/skills/`。

## 变更后的文档维护

完成重要代码或架构变更后：

1. 更新 `docs/design/` 或 `docs/architecture/` 下相关 owner docs；
2. 更新 `docs/logs/<year>/<month-day>.md` 下的日记；
3. 验证达到有意义的 known-good 状态时，更新 `docs/testing/known-good-baselines.md`。
