# 计划

本目录用于保存非平凡执行计划。

是否需要计划由 `make check-trace BASE=<ref>` 按变更涉及的路径判定：命中计划触发条件的变更，同一批里必须有本目录下的计划。

当前计划：

- `2026-08-07-0000-fifth-stage-production-gate.md` — 第五阶段：生产准入强制化（P0 门槛）。状态进行中：切片 30-38 已关闭（35-38 的关闭证据见 `docs/analysis/2026-12-06-0000-known-good-baselines.md`），达梦方言抽样验证仍是上线硬阻断。
- `2026-07-11-0002-fourth-stage-hardening-and-diagnosis.md` — 第四阶段：生产加固与诊断中心。状态部分关闭：切片 18、19 已完成，切片 20、21 部分完成，切片 22（达梦验证）未完成。
- `2026-12-05-0000-console-publish-audit.md` — 切片 39：Console 发布与下线审计、发布接口错误码、前端依赖漏洞。状态已关闭（2026-12-05）。
- `2026-12-05-0001-prod-secrets-fail-fast-and-ci-secret-scan.md` — 切片 40：prod 凭据必填校验（`DB_PASSWORD`、`RUNTIME_PASSWORD`）与 CI 密钥扫描。状态已关闭（2026-12-06 用户复核）。
- `2026-12-06-0000-doc-implementation-gap-closure.md` — 文档与实现差距逐项补齐（切片 41-52）。已关闭（2026-12-06 用户复核）；B3、B6、C4、D3 不在计划内关闭，用户同日决定都暂不实现。
- `2026-12-06-0001-owner-doc-ablation.md` — Owner doc 消融评估（第二轮，预登记）：10 份第一轮未覆盖的 owner doc，B′ 对 C′，2 任务 × 3 次。未按预登记完成，已收尾，结果见 `docs/audits/2026-12-06-0000-owner-doc-ablation-audit.md`；2026-12-06 用户复核关闭。
- `2026-12-05-0002-agent-text-ablation.md` — 面向智能体文本的消融评估（预登记）。18 次运行、判定和预登记动作都已完成，结果见 `docs/audits/2026-12-05-0003-agent-text-audit.md`；2026-12-06 用户复核关闭。
