# 计划

本目录用于保存非平凡执行计划。

是否需要计划，以 `docs/process/application-development-workflow.md` 的“计划触发条件”和“无计划路径”为准。

当前计划：

- `2026-08-07-0000-fifth-stage-production-gate.md` — 第五阶段：生产准入强制化（P0 门槛）。状态进行中：切片 30-38 已关闭（35-38 的关闭证据见 `docs/testing/known-good-baselines.md`），达梦方言抽样验证仍是上线硬阻断。
- `2026-07-11-0002-fourth-stage-hardening-and-diagnosis.md` — 第四阶段：生产加固与诊断中心。状态部分关闭：切片 18、19 已完成，切片 20、21 部分完成，切片 22（达梦验证）未完成。
- `2026-12-05-0000-console-publish-audit.md` — 切片 39：Console 发布与下线审计、发布接口错误码、前端依赖漏洞。状态已关闭（2026-12-05）。
- `2026-12-05-0001-prod-secrets-fail-fast-and-ci-secret-scan.md` — 切片 40：prod 凭据必填校验（`DB_PASSWORD`、`RUNTIME_PASSWORD`）与 CI 密钥扫描。状态已实施并验证，关闭待人工复核。
